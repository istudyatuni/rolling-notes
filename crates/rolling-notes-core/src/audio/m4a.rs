//! Validation of the single-track M4A files used for voice attachments.
mod config;
mod samples;

use std::fs::File;
use std::io::{self, BufReader, Read, Seek, SeekFrom};
use std::path::Path;

use mp4::{BoxHeader, BoxType, FourCC};

fn invalid() -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, "invalid M4A recording")
}

fn take<'a>(data: &mut &'a [u8], n: usize) -> io::Result<&'a [u8]> {
    data.split_off(..n).ok_or_else(invalid)
}

fn u32be(data: &mut &[u8]) -> io::Result<u32> {
    Ok(u32::from_be_bytes(take(data, 4)?.try_into().unwrap()))
}

// BoxHeader normalizes extended (64-bit) sizes to an eight-byte header.
// A zero size extends the box to the end of its parent.
fn payload_len(header: &BoxHeader, available: u64) -> io::Result<u64> {
    if header.size == 0 {
        return Ok(available);
    }
    header
        .size
        .checked_sub(8)
        .filter(|n| *n <= available)
        .ok_or_else(invalid)
}

fn header(reader: &mut impl Read) -> io::Result<BoxHeader> {
    BoxHeader::read(reader).map_err(|e| io::Error::new(io::ErrorKind::InvalidData, e))
}

fn optional_child<'a>(mut data: &'a [u8], tag: &[u8; 4]) -> io::Result<Option<&'a [u8]>> {
    let mut found = None;
    while !data.is_empty() {
        let header = header(&mut data)?;
        let len = payload_len(&header, data.len() as u64)? as usize;
        let payload = take(&mut data, len)?;
        if FourCC::from(header.name).value == *tag && found.replace(payload).is_some() {
            return Err(invalid());
        }
    }
    Ok(found)
}

fn child<'a>(data: &'a [u8], tag: &[u8; 4]) -> io::Result<&'a [u8]> {
    optional_child(data, tag)?.ok_or_else(invalid)
}

fn media_clock(mut mdhd: &[u8]) -> io::Result<(u32, u64)> {
    let version = take(&mut mdhd, 4)?[0];
    match version {
        0 => {
            take(&mut mdhd, 8)?; // Creation and modification time
            Ok((u32be(&mut mdhd)?, u64::from(u32be(&mut mdhd)?)))
        }
        1 => {
            take(&mut mdhd, 16)?;
            Ok((
                u32be(&mut mdhd)?,
                u64::from_be_bytes(take(&mut mdhd, 8)?.try_into().unwrap()),
            ))
        }
        _ => Err(invalid()),
    }
}

/// Reads the indexed AAC data and returns the duration in whole milliseconds.
/// Android MediaMuxer can round timestamps, so allow one AAC frame plus 1 ms
/// when comparing the sample count with the track's declared duration.
pub fn m4a_duration_ms(path: &Path) -> io::Result<i64> {
    let file = File::open(path)?;
    let len = file.metadata()?.len();
    let mut file = BufReader::new(file);
    let mut movie = None;
    let mut media = Vec::new();
    while file.stream_position()? < len {
        let header = header(&mut file)?;
        let start = file.stream_position()?;
        let size = payload_len(&header, len.checked_sub(start).ok_or_else(invalid)?)?;
        let end = start + size;
        match header.name {
            BoxType::MoovBox if movie.is_none() => {
                let mut bytes = Vec::new();
                if file.by_ref().take(size).read_to_end(&mut bytes)? as u64 != size {
                    return Err(invalid());
                }
                movie = Some(bytes);
            }
            BoxType::MoovBox | BoxType::MoofBox => return Err(invalid()),
            BoxType::MdatBox => media.push(start..end),
            _ => (),
        }
        file.seek(SeekFrom::Start(end))?;
    }
    let movie = movie.ok_or_else(invalid)?;
    let mdia = child(child(&movie, b"trak")?, b"mdia")?;
    if child(mdia, b"hdlr")?.get(8..12) != Some(b"soun") {
        return Err(invalid());
    }
    let (timescale, duration) = media_clock(child(mdia, b"mdhd")?)?;
    if timescale == 0 {
        return Err(invalid());
    }
    let stbl = child(child(mdia, b"minf")?, b"stbl")?;
    let rate = config::sample_rate(child(stbl, b"stsd")?)?;
    let (frames, timed_ticks) = samples::validate_chunks(stbl, &media, &mut file)?;
    let samples = u64::from(frames) * u64::from(super::SAMPLES_PER_FRAME);
    let us = u128::from(samples) * 1_000_000 / u128::from(rate);
    let tolerance = 1_024_000_000 / u128::from(rate) + 1000;
    for ticks in [duration, timed_ticks] {
        let declared_us = u128::from(ticks) * 1_000_000 / u128::from(timescale);
        if us.abs_diff(declared_us) > tolerance {
            return Err(invalid());
        }
    }
    Ok(super::duration_ms(samples, rate))
}
