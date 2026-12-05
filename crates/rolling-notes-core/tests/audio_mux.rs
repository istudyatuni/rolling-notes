use std::fs;

use mp4::{AudioObjectType, ChannelConfig, Mp4Reader};
use rolling_notes_core::audio::{adts_duration_ms, m4a_duration_ms, mux_adts_to_m4a};

#[test]
fn prepared_audio_preserves_aac_packets_and_their_sample_clock() {
    let dir = tempfile::tempdir().unwrap();
    let raw = dir.path().join("input.adts");
    let prepared = dir.path().join("output.part");
    let mut frame = [0xff, 0xf1, 0x50, 0x40, 1, 0x7f, 0xfc, 1, 0x18, 0x20, 7];
    for (index, rate) in [
        96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350,
    ]
    .into_iter()
    .enumerate()
    {
        frame[2] = 0x40 | (index as u8) << 2;
        // Cross a one-second MP4 chunk boundary and finish with an incomplete ADTS frame.
        let mut capture = frame.repeat(100);
        capture.extend_from_slice(&frame[..10]);
        fs::write(&raw, capture).unwrap();
        let duration = 100 * 1024 * 1000 / i64::from(rate);
        assert_eq!(adts_duration_ms(&raw).unwrap(), duration);
        assert_eq!(mux_adts_to_m4a(&raw, &prepared).unwrap(), duration);
        assert_eq!(m4a_duration_ms(&prepared).unwrap(), duration);
        let file = fs::File::open(&prepared).unwrap();
        let size = file.metadata().unwrap().len();
        let mut reader = Mp4Reader::read_header(file, size).unwrap();
        let track = &reader.tracks()[&1];
        assert_eq!(track.channel_config().unwrap(), ChannelConfig::Mono);
        assert_eq!(
            track.audio_profile().unwrap(),
            AudioObjectType::AacLowComplexity
        );
        assert_eq!(track.sample_freq_index().unwrap().freq(), rate);
        assert_eq!(track.timescale(), rate);
        assert_eq!(track.sample_count(), 100);
        for id in 1..=100 {
            let sample = reader.read_sample(1, id).unwrap().unwrap();
            assert_eq!(sample.start_time, u64::from(id - 1) * 1024);
            assert_eq!(sample.duration, 1024);
            assert_eq!(sample.bytes.as_ref(), &frame[7..]);
        }
    }
}
