use std::io;

use mp4::{BoxType, SampleFreqIndex};

use super::{child, invalid, optional_child, take, u32be};

pub(super) fn sample_rate(mut stsd: &[u8]) -> io::Result<u32> {
    if u32be(&mut stsd)? != 0 || u32be(&mut stsd)? != 1 {
        return Err(invalid());
    }
    let entry_header = super::header(&mut stsd)?;
    let available = stsd.len() as u64;
    if entry_header.name != BoxType::Mp4aBox
        || super::payload_len(&entry_header, available)? != available
    {
        return Err(invalid());
    }
    let mut entry = stsd;
    let header = take(&mut entry, 28)?;
    // Version 1 of the QuickTime sound sample description adds four packet fields.
    match &header[8..10] {
        [0, 0] => (),
        [0, 1] => {
            take(&mut entry, 16)?;
        }
        _ => return Err(invalid()),
    }
    let mut esds = match optional_child(entry, b"esds")? {
        Some(esds) => esds,
        None => child(child(entry, b"wave")?, b"esds")?,
    };
    if u32be(&mut esds)? != 0 {
        return Err(invalid());
    }
    let mut es = descriptor(esds, 0x03)?;
    let flags = take(&mut es, 3)?[2];
    if flags & 0x80 != 0 {
        take(&mut es, 2)?; // dependsOn_ES_ID
    }
    if flags & 0x40 != 0 {
        let url_len = take(&mut es, 1)?[0];
        take(&mut es, usize::from(url_len))?;
    }
    if flags & 0x20 != 0 {
        take(&mut es, 2)?; // OCR_ES_Id
    }

    let mut decoder = descriptor(es, 0x04)?;
    let header = take(&mut decoder, 13)?;
    // MPEG-4 audio or MPEG-2 AAC-LC, carried in an audio stream descriptor.
    if !matches!(header[0], 0x40 | 0x67) || header[1] >> 2 != 5 {
        return Err(invalid());
    }
    aac_lc_rate(descriptor(decoder, 0x05)?)
}

/// MPEG-4 descriptor sizes use one to four big-endian groups of seven bits.
fn descriptor(mut input: &[u8], wanted: u8) -> io::Result<&[u8]> {
    while !input.is_empty() {
        let tag = take(&mut input, 1)?[0];
        let mut size = 0;
        for i in 0..4 {
            let byte = take(&mut input, 1)?[0];
            size = (size << 7) | usize::from(byte & 0x7f);
            if byte & 0x80 == 0 {
                break;
            }
            if i == 3 {
                return Err(invalid());
            }
        }
        let payload = take(&mut input, size)?;
        if tag == wanted {
            // Later descriptors (e.g. the SL config) do not describe the AAC stream.
            return Ok(payload);
        }
    }
    Err(invalid())
}

fn aac_lc_rate(mut asc: &[u8]) -> io::Result<u32> {
    let header = take(&mut asc, 2)?;
    if header[0] >> 3 != 2 {
        return Err(invalid());
    }
    let index = ((header[0] & 7) << 1) | (header[1] >> 7);
    let (rate, layout) = if index == 15 {
        // The explicit 24-bit frequency starts after the nine-bit profile/index prefix.
        let tail = take(&mut asc, 3)?;
        let rate = u32::from_be_bytes([header[1] & 0x7f, tail[0], tail[1], tail[2]]) >> 7;
        if !(0..13)
            .filter_map(|i| SampleFreqIndex::try_from(i).ok())
            .any(|i| i.freq() == rate)
        {
            return Err(invalid());
        }
        (rate, tail[2])
    } else {
        (
            SampleFreqIndex::try_from(index)
                .map_err(|_| invalid())?
                .freq(),
            header[1],
        )
    };
    // The sample entry can report stereo even for mono AAC. The channel configuration
    // in the ASC is authoritative. Our duration calculation assumes 1024 samples per frame.
    if layout & 0x7f != 0x08 {
        return Err(invalid());
    }
    // A backwards-compatible HE-AAC stream can start with the AAC-LC object type.
    if let [0x56, 0xe5, flags, ..] = asc
        && flags & 0x80 != 0
    {
        return Err(invalid());
    }
    Ok(rate)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_indexed_and_explicit_aac_lc_frequencies() {
        assert_eq!(aac_lc_rate(&[0x12, 0x08, 0x56, 0xe5, 0x00]).unwrap(), 44100);
        assert_eq!(aac_lc_rate(&[0x17, 0x80, 0x56, 0x22, 0x08]).unwrap(), 44100);
        assert!(aac_lc_rate(&[0x17, 0x80, 0x56, 0xce, 0x08]).is_err()); // 44444 Hz
        assert!(aac_lc_rate(&[0x12, 0x08, 0x56, 0xe5, 0x80]).is_err()); // SBR enabled
        assert!(aac_lc_rate(&[0x12, 0x10]).is_err()); // stereo
        assert!(aac_lc_rate(&[0x12, 0x0c]).is_err()); // 960-sample frames
    }

    #[test]
    fn bounds_descriptor_payloads_and_lengths() {
        assert_eq!(
            descriptor(&[5, 0x80, 0x80, 0x80, 2, 0x12, 8], 5).unwrap(),
            [0x12, 8]
        );
        assert!(descriptor(&[5, 3, 0x12, 8], 5).is_err());
        assert!(descriptor(&[5, 0x80, 0x80, 0x80, 0x80, 0], 5).is_err());
    }
}
