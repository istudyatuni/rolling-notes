use super::{Error, Result};
use regex::Regex;
use std::sync::LazyLock;

/// Recorded local date/time with its UTC offset. The caller supplies a zone ID
/// recognized by the platform (e.g. `Europe/Moscow` or `+03:00`).
/// Storage retains both strings without consulting the machine's current time zone.
#[derive(Clone, Copy, Debug)]
pub struct Timestamp<'a> {
    pub date_time: &'a str,
    pub zone_id: &'a str,
}

impl Timestamp<'_> {
    pub(super) fn validate(&self) -> Result<()> {
        let Some((date, time)) = self.date_time.split_once('T') else {
            return Err(Error::InvalidInput("expected an ISO offset date-time"));
        };
        validate_day(date)?;
        // OffsetDateTime supports seconds in historical offsets and nanosecond precision.
        static TIME: LazyLock<Regex> = LazyLock::new(|| {
            Regex::new(
                r"(?x)^
                (?:[01][0-9]|2[0-3]):[0-5][0-9]         # hour and minute
                (?::[0-5][0-9](?:\.[0-9]{1,9})?)?       # seconds and fraction
                (?:Z|[+-](?:
                    (?:0[0-9]|1[0-7]):[0-5][0-9](?::[0-5][0-9])?
                    |18:00(?::00)?
                ))$",
            )
            .unwrap()
        });
        if !TIME.is_match(time) {
            return Err(Error::InvalidInput("expected an ISO offset date-time"));
        }
        if self.zone_id.is_empty() || self.zone_id.chars().any(char::is_whitespace) {
            return Err(Error::InvalidInput("expected a platform time zone ID"));
        }
        Ok(())
    }
}

/// Accepts the canonical spelling produced by java.time.LocalDate.toString().
pub(super) fn validate_day(day: &str) -> Result<()> {
    static DATE: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r"^([0-9]{4}|-[0-9]{4}|[+-][1-9][0-9]{4,8})-([0-9]{2})-([0-9]{2})$").unwrap()
    });
    let invalid = || Error::InvalidInput("expected a calendar day in ISO format");
    let captures = DATE.captures(day).ok_or_else(invalid)?;
    let year: i32 = captures[1].parse().unwrap();
    let month: u8 = captures[2].parse().unwrap();
    let number: u8 = captures[3].parse().unwrap();
    let limit = match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 if year % 4 == 0 && (year % 100 != 0 || year % 400 == 0) => 29,
        2 => 28,
        _ => return Err(invalid()),
    };
    if &captures[1] == "-0000" || !(1..=limit).contains(&number) {
        return Err(invalid());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_room_dates_and_offset_timestamps_without_normalizing_them() {
        for date in ["0000-02-29", "-0001-12-31", "+10000-01-01", "2000-02-29"] {
            validate_day(date).unwrap();
        }
        for date in [
            "1900-02-29",
            "2026-04-31",
            "2026-00-01",
            "2026-1-01",
            "-0000-01-01",
        ] {
            assert!(validate_day(date).is_err());
        }
        for (time, valid) in [
            ("00:00Z", true),
            ("23:59:01.123456789-17:59:59", true),
            ("12:34:56+18:00", true),
            ("24:00Z", false),
            ("12:00:60Z", false),
            ("12:34:56+18:01", false),
            ("12:34", false),
        ] {
            let date_time = format!("2026-12-05T{time}");
            assert_eq!(
                Timestamp {
                    date_time: &date_time,
                    zone_id: "UTC"
                }
                .validate()
                .is_ok(),
                valid
            );
        }
    }
}
