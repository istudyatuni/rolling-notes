use std::io::{self, Read};

use mp4::SampleFreqIndex;

pub(super) struct AdtsReader<R> {
    input: R,
    frequency_index: Option<SampleFreqIndex>,
    // The 13-bit ADTS frame length includes the seven-byte fixed and variable headers.
    body: [u8; 8191 - 7],
    finished: bool,
}

impl<R: Read> AdtsReader<R> {
    pub(super) fn new(input: R) -> Self {
        Self {
            input,
            frequency_index: None,
            body: [0; 8191 - 7],
            finished: false,
        }
    }

    /// Yields the complete prefix of a mono AAC-LC capture, including after process death.
    pub(super) fn next_frame(&mut self) -> io::Result<Option<(SampleFreqIndex, &[u8])>> {
        if self.finished {
            return Ok(None);
        }
        self.finished = true;
        let mut header = [0; 7];
        if !read_complete(&mut self.input, &mut header)? {
            return Ok(None);
        }
        let Ok(index) = SampleFreqIndex::try_from((header[2] >> 2) & 15) else {
            return Ok(None);
        };
        let channels = ((header[2] & 1) << 2) | (header[3] >> 6);
        if header[0] != 0xff
            || header[1] & 0xf6 != 0xf0
            || header[2] >> 6 != 1
            || channels != 1
            || header[6] & 3 != 0
            || self
                .frequency_index
                .is_some_and(|previous| previous != index)
        {
            return Ok(None);
        }
        let frame_len = (usize::from(header[3] & 3) << 11)
            | (usize::from(header[4]) << 3)
            | usize::from(header[5] >> 5);
        let crc_len = if header[1] & 1 == 0 { 2 } else { 0 };
        if frame_len <= header.len() + crc_len {
            return Ok(None);
        }
        let body = &mut self.body[..frame_len - header.len()];
        if !read_complete(&mut self.input, body)? {
            return Ok(None);
        }
        self.frequency_index = Some(index);
        self.finished = false;
        Ok(Some((index, &body[crc_len..])))
    }
}

fn read_complete(input: &mut impl Read, buffer: &mut [u8]) -> io::Result<bool> {
    match input.read_exact(buffer) {
        Ok(()) => Ok(true),
        Err(e) if e.kind() == io::ErrorKind::UnexpectedEof => Ok(false),
        Err(e) => Err(e),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const FRAME: [u8; 11] = [0xff, 0xf1, 0x50, 0x40, 1, 0x7f, 0xfc, 1, 0x18, 0x20, 7];

    #[test]
    fn recovers_complete_frames_at_every_tail_cut() {
        let crc_frame = [
            &[0xff, 0xf0, 0x50, 0x40, 1, 0xbf, 0xfc, 0xab, 0xcd],
            &FRAME[7..],
        ]
        .concat();
        for frame in [FRAME.as_slice(), crc_frame.as_slice()] {
            for cut in 0..=frame.len() {
                let input = [frame, &frame[..cut]].concat();
                let mut reader = AdtsReader::new(input.as_slice());
                assert_eq!(
                    reader.next_frame().unwrap(),
                    Some((SampleFreqIndex::Freq44100, &FRAME[7..]))
                );
                if cut == frame.len() {
                    assert_eq!(
                        reader.next_frame().unwrap(),
                        Some((SampleFreqIndex::Freq44100, &FRAME[7..]))
                    );
                }
                assert_eq!(reader.next_frame().unwrap(), None);
            }
        }
    }

    #[test]
    fn stops_at_unsupported_headers_or_rate_changes() {
        for (byte, value) in [
            (0, 0),
            (1, 0xf7),
            (2, 0x7c),
            (2, 0x90),
            (3, 0x80),
            (5, 0),
            (6, 0xfd),
            (2, 0x4c),
        ] {
            let mut other = FRAME;
            other[byte] = value;
            if byte == 5 {
                other[4] = 0; // Declared length is shorter than its header.
            }
            let input = [FRAME, other, FRAME].concat();
            let mut reader = AdtsReader::new(input.as_slice());
            assert_eq!(
                reader.next_frame().unwrap(),
                Some((SampleFreqIndex::Freq44100, &FRAME[7..]))
            );
            assert_eq!(reader.next_frame().unwrap(), None);
            assert_eq!(reader.next_frame().unwrap(), None);
        }
    }
}
