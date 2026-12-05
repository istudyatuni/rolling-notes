#[derive(Clone, Copy, Debug)]
pub struct RecordingPeak {
    pub interval_ms: i64,
    pub amplitude: i32,
}

/// Averages microphone peaks over 64 equal parts of the active recording time.
pub fn recording_waveform(peaks: &[RecordingPeak]) -> Option<[u8; 64]> {
    let active = peaks.iter().filter(|peak| peak.interval_ms > 0);
    let duration: u128 = active.clone().map(|peak| peak.interval_ms as u128).sum();
    if duration == 0 {
        return None;
    }

    let mut levels = [0; 64];
    // Measure time in 1/64 ms ticks so even a 1 ms recording fills all bars.
    // In these units each bar is exactly 'duration' ticks wide.
    let mut bar = 0;
    let mut bar_left = duration;
    let mut weighted_sum = 0.0;
    for peak in active {
        let amplitude = f64::from(peak.amplitude.clamp(0, i32::from(i16::MAX)));
        let mut peak_left = peak.interval_ms as u128 * levels.len() as u128;
        while peak_left > 0 {
            let overlap = peak_left.min(bar_left);
            weighted_sum += overlap as f64 * amplitude;
            peak_left -= overlap;
            bar_left -= overlap;
            if bar_left == 0 {
                levels[bar] =
                    (weighted_sum / duration as f64 * 255.0 / f64::from(i16::MAX)).round() as u8;
                bar += 1;
                bar_left = duration;
                weighted_sum = 0.0;
            }
        }
    }
    Some(levels)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn peak(interval_ms: i64, amplitude: i32) -> RecordingPeak {
        RecordingPeak {
            interval_ms,
            amplitude,
        }
    }

    #[test]
    fn weights_peaks_across_bar_boundaries() {
        let mut expected = [0; 64];
        expected[31] = 128;
        expected[32..].fill(255);
        assert_eq!(
            recording_waveform(&[peak(63, 0), peak(65, 32767)]),
            Some(expected)
        );
    }

    #[test]
    fn distinguishes_missing_samples_from_silence_and_clamps_amplitudes() {
        assert_eq!(recording_waveform(&[]), None);
        assert_eq!(recording_waveform(&[peak(0, 32767), peak(-1, 100)]), None);
        assert_eq!(recording_waveform(&[peak(1, 0)]), Some([0; 64]));
        assert_eq!(recording_waveform(&[peak(1, -1)]), Some([0; 64]));
        assert_eq!(recording_waveform(&[peak(1, 40000)]), Some([255; 64]));
    }
}
