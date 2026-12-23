"""The file with the weather of many cities: how it is made and how it is read (Y4)."""
import math
import os
import sys
import unittest
from datetime import date, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

sys.path.insert(0, str(Path(__file__).parent))
import weather  # noqa: E402

DAY = date(2026, 3, 4)
SAMPLE = Path(__file__).parents[1] / "core/src/test/resources/weather.aniki"


def hours(of, days=6):
    """An hour is worth what [of] says of its number since 1970. They begin two days before [DAY]."""
    first = weather.hour_of(DAY - timedelta(days=2), 0, ZoneInfo("UTC"))
    return [of(first + i) for i in range(24 * days)], first


def sample() -> bytes:
    """Two invented cities and forty days, for the reader in the app."""
    columns = [[bytes(0 if (i + c) % 17 == 0 else 1 + (i * (k + 1) + c * 40) % 200 for i in range(40)) for k in range(len(weather.COLUMNS))] for c in range(2)]
    return weather.pack(DAY, 40, DAY + timedelta(days=41), [["Exampleville", "Nowhere", 10.0, 20.0, "Etc/GMT-2"], ["Sampleton", "Nowhere", -30.5, 150.25, "Etc/GMT+5"]], columns)


class WeatherTest(unittest.TestCase):
    def test_every_column_is_filled(self):
        self.assertEqual(len(weather.COLUMNS), sum(weather.WIDE.get(sums, 1) for _, _, sums in weather.READS))
        self.assertEqual(len(weather.COLUMNS), len({c[0] for c in weather.COLUMNS}))

    def test_a_byte_is_as_good_as_the_number(self):
        for column in weather.COLUMNS:
            low, high = weather.of_byte(1, column), weather.of_byte(255, column)
            for i in range(200):
                value = low + (high - low) * i / 200
                back = weather.of_byte(weather.to_byte(value, column), column)
                fine = column[3] / 2 if column[2] == "even" else column[3] * (math.sqrt(value / column[3]) + 0.3)
                self.assertLessEqual(abs(back - value), fine + 1e-9, f"{column[0]} {value} came back as {back}")
        self.assertIsNone(weather.of_byte(weather.to_byte(None, weather.COLUMNS[0]), weather.COLUMNS[0]))
        self.assertEqual(255, weather.to_byte(1e9, weather.COLUMNS[0]))

    def test_a_day_is_the_day_of_the_city(self):
        # Warmest at three in the afternoon where the clock is nine and a half hours ahead.
        zone = ZoneInfo("Australia/Darwin")
        some, first = hours(lambda h: 25 + 5 * math.cos((h + 9.5 - 15) / 24 * 2 * math.pi))
        low, high, night = weather.temperature(some, first, DAY, zone)
        self.assertAlmostEqual(20, low, delta=0.1)
        self.assertAlmostEqual(30, high, delta=0.1)
        self.assertLess(night, 22)
        # Rain in one hour, a little before midnight there, falls on that day and not on the next.
        late = weather.hour_of(DAY, 23, zone)
        some, first = hours(lambda h: 7.5 if h == late else 0)
        self.assertEqual([7.5, 1], weather.rain(some, first, DAY, zone))
        self.assertEqual([0, 0], weather.rain(some, first, DAY + timedelta(days=1), zone))

    def test_pressure_is_told_in_hundreds_of_pascals(self):
        some, first = hours(lambda h: 101_300 if h % 2 else 100_900)
        middle, wide = weather.pressure(some, first, DAY, ZoneInfo("UTC"))
        self.assertAlmostEqual(1011, middle)
        self.assertAlmostEqual(4, wide)

    def test_a_number_in_the_wrong_unit_is_noticed(self):
        fine = [bytes([60 + k] * 40) for k in range(len(weather.COLUMNS))]
        def file(columns):
            return weather.pack(DAY, 40, DAY, [["Exampleville", "Nowhere", 10.0, 20.0, "UTC"], ["Sampleton", "Nowhere", 1.0, 2.0, "UTC"]], [columns, [fine[0], bytes([200] * 40), *fine[2:]]])

        self.assertEqual([], weather.odd(file([fine[0], bytes([150] * 40), *fine[2:]])))
        self.assertIn("pressure", str(weather.odd(file([fine[0], bytes([150] * 40), *fine[2:6], bytes([255] * 40), *fine[7:]]))))

    def test_the_day_on_which_the_clocks_change_is_shorter(self):
        zone, spring = ZoneInfo("Europe/London"), date(2026, 3, 29)
        a, b = weather.of_day(spring, zone)
        self.assertEqual(23, b - a)

    def test_what_is_missing_stays_unknown(self):
        zone, nan = ZoneInfo("UTC"), float("nan")
        noon = weather.hour_of(DAY, 12, zone)
        some, first = hours(lambda h: nan if h < noon else 10.0)
        self.assertEqual([None, None, None], weather.temperature(some, first, DAY, zone))
        self.assertEqual([10.0], weather.average(some, first, DAY + timedelta(days=1), zone))
        self.assertEqual([None], weather.eight_hours(some, first, DAY, zone))
        self.assertEqual([None], weather.average(some, first, DAY + timedelta(days=30), zone), "and so does what isn't there yet")

    def test_the_file_gives_back_what_went_in(self):
        data = sample()
        head, table = weather.unpack(data)
        self.assertEqual(["Exampleville", "Sampleton"], [c[0] for c in head["cities"]])
        self.assertEqual((DAY - date(1970, 1, 1)).days, head["first"])
        self.assertEqual(1 + (7 * 3 + 40) % 200, table[1][2][7])
        self.assertTrue(any("CC BY 4.0" in s for s in head["sources"]))
        if os.environ.get("ANIKI_WRITE_PAGES"):
            SAMPLE.write_bytes(data)
        # Another zlib may press it differently. What is in it has to be the same.
        self.assertEqual((head, table), weather.unpack(SAMPLE.read_bytes()), "run ANIKI_WRITE_PAGES=1 python3 tools/test_weather.py")

    def test_a_suburb_has_no_weather_of_its_own(self):
        def place(name, people, latitude, longitude, zone="UTC"):
            return {"NAME": name, "ADM0NAME": "Nowhere", "POP_MAX": people, "LATITUDE": latitude, "LONGITUDE": longitude, "TIMEZONE": zone}

        some = [place("Small", 5, 50, 50), place("Large", 9, 10, 20), place("Beside it", 8, 10.2, 20.2), place("Unknown clock", 7, 0, 0, "Nowhere/None")]
        self.assertEqual(["Large", "Small"], [c[0] for c in weather.largest(some, 5)])

    def test_a_city_by_the_sea_gets_the_weather_of_the_land(self):
        ground = [[-999.0] * 8 for _ in range(5)]
        ground[2][5] = 12.0
        city = [["Port", "Nowhere", 0.0, 0.0]]
        self.assertEqual([(2, 4)], weather.spots(city, 5, 8))
        self.assertEqual([(2, 5)], weather.spots(city, 5, 8, ground))


if __name__ == "__main__":
    unittest.main()
