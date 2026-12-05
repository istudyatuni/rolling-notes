use std::{fs, io};

use rolling_notes_core::audio::m4a_duration_ms;

// From the Kotlin ZIP interoperability test: ten mono AAC-LC silence frames at 44.1 kHz.
const RECORDING: &[u8] = include_bytes!("fixtures/mono-aac.m4a");

fn validate(bytes: &[u8]) -> io::Result<i64> {
    let file = tempfile::NamedTempFile::new()?;
    fs::write(file.path(), bytes)?;
    m4a_duration_ms(file.path())
}

fn marker(bytes: &[u8], pattern: &[u8]) -> usize {
    bytes
        .windows(pattern.len())
        .position(|w| w == pattern)
        .unwrap()
}

#[test]
fn reads_duration_from_legacy_backup() {
    assert_eq!(validate(RECORDING).unwrap(), 232);
}

#[test]
fn rejects_truncated_audio_even_when_all_metadata_is_present() {
    let mut damaged = RECORDING.to_vec();
    let mdat = marker(&damaged, b"mdat") - 4;
    let size = u32::from_be_bytes(damaged[mdat..mdat + 4].try_into().unwrap());
    // The sample table still indexes the whole final frame. Its last byte would
    // now be read from the intact moov box that immediately follows the audio.
    damaged.remove(mdat + size as usize - 1);
    damaged[mdat..mdat + 4].copy_from_slice(&(size - 1).to_be_bytes());
    assert!(validate(&damaged).is_err());
}

#[test]
fn checks_aac_profile_and_channels() {
    // The esds DecoderSpecificInfo carries the two-byte AudioSpecificConfig.
    let config = marker(RECORDING, &[0x05, 0x80, 0x80, 0x80, 0x02, 0x12, 0x08]) + 5;
    for unsupported in [[0x0a, 0x08], [0x12, 0x10]] {
        // AAC Main mono, AAC-LC stereo
        let mut damaged = RECORDING.to_vec();
        damaged[config..config + 2].copy_from_slice(&unsupported);
        assert!(validate(&damaged).is_err());
    }
}

#[test]
fn rejects_track_duration_that_disagrees_with_frame_count() {
    let mut damaged = RECORDING.to_vec();
    // Version 0 mdhd uses a 32-bit duration following the track timescale.
    let duration = marker(&damaged, b"mdhd") + 20;
    damaged[duration..duration + 4].copy_from_slice(&20_480u32.to_be_bytes());
    assert!(validate(&damaged).is_err());
}
