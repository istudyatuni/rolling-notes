//! Processing for the mono AAC-LC recordings produced by the microphone.

mod adts;
mod m4a;
pub use m4a::m4a_duration_ms;

use std::fs::File;
use std::io::{self, BufReader, BufWriter, Write};
use std::path::Path;

use adts::AdtsReader;
use mp4::{AacConfig, Bytes, ChannelConfig, Mp4Config, Mp4Sample, Mp4Writer, TrackConfig};

const SAMPLES_PER_FRAME: u32 = 1024;

fn duration_ms(samples: u64, sample_rate: u32) -> i64 {
    (samples * 1000 / u64::from(sample_rate)) as i64
}

/// Measures the complete prefix. A draft can exist before its microphone file is created.
pub fn adts_duration_ms(path: &Path) -> io::Result<i64> {
    let file = match File::open(path) {
        Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(0),
        result => result?,
    };
    let mut reader = AdtsReader::new(BufReader::new(file));
    let Some((frequency, _)) = reader.next_frame()? else {
        return Ok(0);
    };
    let mut samples = u64::from(SAMPLES_PER_FRAME);
    while reader.next_frame()?.is_some() {
        samples += u64::from(SAMPLES_PER_FRAME);
    }
    Ok(duration_ms(samples, frequency.freq()))
}

/// Writes complete AAC frames to the draft's staging file and returns their duration.
/// The caller owns the staging path exclusively and may retry there after interruption.
pub fn mux_adts_to_m4a(raw: &Path, prepared: &Path) -> mp4::Result<i64> {
    let mut reader = AdtsReader::new(BufReader::new(File::open(raw)?));
    let (frequency, first_frame) = reader
        .next_frame()?
        .ok_or(mp4::Error::InvalidData("no complete AAC frames"))?;
    let rate = frequency.freq();
    let audio = AacConfig {
        freq_index: frequency,
        chan_conf: ChannelConfig::Mono,
        ..AacConfig::default()
    };
    // Both clocks use PCM samples so a 1024-sample frame has an exact duration.
    let config = Mp4Config {
        major_brand: (*b"M4A ").into(),
        minor_version: 0,
        compatible_brands: vec![(*b"M4A ").into(), (*b"isom").into(), (*b"mp42").into()],
        timescale: rate,
    };
    let output = BufWriter::new(File::create(prepared)?);
    let mut writer = Mp4Writer::write_start(output, &config)?;
    writer.add_track(&TrackConfig {
        timescale: rate,
        ..TrackConfig::from(audio)
    })?;
    let mut samples = 0;
    let mut payload = first_frame;
    loop {
        writer.write_sample(
            1,
            &Mp4Sample {
                start_time: samples,
                duration: SAMPLES_PER_FRAME,
                rendering_offset: 0,
                is_sync: true,
                bytes: Bytes::copy_from_slice(payload),
            },
        )?;
        samples += u64::from(SAMPLES_PER_FRAME);
        let Some((_, next)) = reader.next_frame()? else {
            break;
        };
        payload = next;
    }
    writer.write_end()?;
    writer.into_writer().flush()?;
    Ok(duration_ms(samples, rate))
}
