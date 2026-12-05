use std::fs::File;
use std::io::{self, BufReader, Read, Seek, SeekFrom};
use std::ops::Range;

use super::{child, invalid, optional_child, take, u32be};

const MAX_SAMPLE_SIZE: u32 = 8192;

// Each of these version-zero full boxes starts with version and flags.
fn fields(box_data: &[u8]) -> io::Result<&[u8]> {
    let mut data = box_data;
    if u32be(&mut data)? != 0 {
        return Err(invalid());
    }
    Ok(data)
}

fn table(box_data: &[u8], entry_size: usize) -> io::Result<&[u8]> {
    let mut data = fields(box_data)?;
    let count = u32be(&mut data)? as usize;
    if count == 0 || count.checked_mul(entry_size) != Some(data.len()) {
        return Err(invalid());
    }
    Ok(data)
}

enum SampleSizes<'a> {
    Fixed(u32),
    Packed { bits: u8, data: &'a [u8] },
}

impl<'a> SampleSizes<'a> {
    fn read(stbl: &'a [u8]) -> io::Result<(Self, u32)> {
        let standard = optional_child(stbl, b"stsz")?;
        let compact = optional_child(stbl, b"stz2")?;
        let (bits, count, data) = match (standard, compact) {
            (Some(stsz), None) => {
                let mut data = fields(stsz)?;
                let size = u32be(&mut data)?;
                let count = u32be(&mut data)?;
                if size != 0 {
                    if size > MAX_SAMPLE_SIZE || count == 0 || !data.is_empty() {
                        return Err(invalid());
                    }
                    return Ok((Self::Fixed(size), count));
                }
                (32, count, data)
            }
            (None, Some(stz2)) => {
                let mut data = fields(stz2)?;
                // Three reserved bytes followed by a 4-, 8- or 16-bit field size.
                let bits = u32be(&mut data)?;
                if !matches!(bits, 4 | 8 | 16) {
                    return Err(invalid());
                }
                let count = u32be(&mut data)?;
                (bits as u8, count, data)
            }
            _ => return Err(invalid()),
        };
        if count == 0 || (u64::from(count) * u64::from(bits)).div_ceil(8) != data.len() as u64 {
            return Err(invalid());
        }
        Ok((Self::Packed { bits, data }, count))
    }

    fn chunk_bytes(&self, samples: Range<u32>) -> io::Result<u64> {
        let (bits, data) = match *self {
            Self::Fixed(size) => {
                return Ok(u64::from(size) * u64::from(samples.end - samples.start));
            }
            Self::Packed { bits, data } => (bits, data),
        };
        let mut bytes = 0;
        for sample in samples {
            let i = sample as usize;
            // The caller checked the sample range; read() checked the packed table length.
            let size = match bits {
                4 if i.is_multiple_of(2) => u32::from(data[i / 2] >> 4),
                4 => u32::from(data[i / 2] & 15),
                8 => u32::from(data[i]),
                16 => u32::from(u16::from_be_bytes([data[2 * i], data[2 * i + 1]])),
                32 => u32be(&mut &data[4 * i..])?,
                _ => return Err(invalid()),
            };
            if !(1..=MAX_SAMPLE_SIZE).contains(&size) {
                return Err(invalid());
            }
            bytes += u64::from(size);
        }
        Ok(bytes)
    }
}

fn track_ticks(stbl: &[u8], frame_count: u32) -> io::Result<u64> {
    let mut times = table(child(stbl, b"stts")?, 8)?;
    let mut count = 0u32;
    let mut ticks = 0;
    while !times.is_empty() {
        let n = u32be(&mut times)?;
        let delta = u32be(&mut times)?;
        count = count.checked_add(n).ok_or_else(invalid)?;
        if n == 0 || count > frame_count {
            return Err(invalid());
        }
        ticks += u64::from(n) * u64::from(delta);
    }
    if count != frame_count {
        return Err(invalid());
    }
    Ok(ticks)
}

pub(super) fn validate_chunks(
    stbl: &[u8],
    media: &[Range<u64>],
    file: &mut BufReader<File>,
) -> io::Result<(u32, u64)> {
    let (sizes, frame_count) = SampleSizes::read(stbl)?;
    let ticks = track_ticks(stbl, frame_count)?;
    let stco = optional_child(stbl, b"stco")?;
    let co64 = optional_child(stbl, b"co64")?;
    let (mut offsets, width) = match (stco, co64) {
        (Some(b), None) => (table(b, 4)?, 4),
        (None, Some(b)) => (table(b, 8)?, 8),
        _ => return Err(invalid()),
    };
    let after_last = (offsets.len() / width) as u64 + 1;
    let mut runs = table(child(stbl, b"stsc")?, 12)?;
    let mut chunk = 1;
    let mut sample = 0u32;
    let mut buffer = [0; 8192];
    let mut available: u64 = media.iter().map(|r| r.end - r.start).sum();
    while !runs.is_empty() {
        let first = u64::from(u32be(&mut runs)?);
        let per_chunk = u32be(&mut runs)?;
        let description = u32be(&mut runs)?;
        let next = if runs.is_empty() {
            after_last
        } else {
            u64::from(u32be(&mut &runs[..])?)
        };
        if first != chunk
            || per_chunk == 0
            || description != 1
            || next <= first
            || next > after_last
        {
            return Err(invalid());
        }
        for _ in first..next {
            let offset = if width == 4 {
                u64::from(u32be(&mut offsets)?)
            } else {
                u64::from_be_bytes(take(&mut offsets, 8)?.try_into().unwrap())
            };
            let end_sample = sample.checked_add(per_chunk).ok_or_else(invalid)?;
            if end_sample > frame_count {
                return Err(invalid());
            }
            let size = sizes.chunk_bytes(sample..end_sample)?;
            sample = end_sample;
            // mdat ranges are in file order. A chunk must fit inside one payload.
            let i = media.partition_point(|r| r.end <= offset);
            let payload = media.get(i).ok_or_else(invalid)?;
            if offset < payload.start || size > payload.end - offset {
                return Err(invalid());
            }
            available = available.checked_sub(size).ok_or_else(invalid)?;
            file.seek(SeekFrom::Start(offset))?;
            let mut left = size;
            while left > 0 {
                let n = left.min(buffer.len() as u64) as usize;
                file.read_exact(&mut buffer[..n])?;
                left -= n as u64;
            }
        }
        chunk = next;
    }
    if sample != frame_count {
        return Err(invalid());
    }
    Ok((frame_count, ticks))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn full_box(tag: &[u8; 4], words: &[u32], tail: &[u8]) -> Vec<u8> {
        let size = (12 + words.len() * 4 + tail.len()) as u32;
        let mut bytes = size.to_be_bytes().to_vec();
        bytes.extend(tag);
        bytes.extend([0; 4]); // version and flags
        bytes.extend(words.iter().flat_map(|w| w.to_be_bytes()));
        bytes.extend(tail);
        bytes
    }

    #[test]
    fn reads_variable_samples_across_chunk_runs_and_separate_media_ranges() {
        let file = tempfile::tempfile().unwrap();
        file.set_len(11).unwrap();
        let mut file = BufReader::new(file);
        let media = [1..4, 8..11];
        for mut stbl in [
            full_box(b"stz2", &[4, 3], &[0x21, 0x30]), // Odd number of 4-bit entries
            full_box(b"stz2", &[8, 3], &[2, 1, 3]),
            full_box(b"stz2", &[16, 3], &[0, 2, 0, 1, 0, 3]),
            full_box(b"stsz", &[0, 3, 2, 1, 3], &[]),
        ] {
            stbl.extend(full_box(b"co64", &[2, 0, 1, 0, 8], &[]));
            stbl.extend(full_box(b"stsc", &[2, 1, 2, 1, 2, 1, 1], &[]));
            stbl.extend(full_box(b"stts", &[1, 3, 1024], &[]));
            assert_eq!(
                validate_chunks(&stbl, &media, &mut file).unwrap(),
                (3, 3072)
            );
        }
    }
}
