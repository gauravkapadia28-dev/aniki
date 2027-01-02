# What Aniki stores

Written from `Streams.kt`; change it there. Times are UTC milliseconds with the local offset beside them.

| Stream | Kind | What it is | Numbers |
| --- | --- | --- | --- |
| `recorder.start` | event | The recorder started: why, which app version, and what ended the last run |  |
| `recorder.source` | event | A source changed state: working, waiting for a permission, missing, off or failing |  |
| `recorder.pace` | event | The recorder slowed down or went back to its usual pace: why, and which sources are held back |  |
| `recorder.cost` | event | What each source took from the battery since the last entry, by the recorder's own estimate, and what Android counted for the app |  |
| `recorder.note` | event | Anything the recorder had to work around |  |
| `recorder.erased` | event | Something was taken out of the ledger by its owner. How many entries there were, their numbers, and prints by which an import is known again, but not what it was |  |
| `recorder.blank` | event | From when to when nothing is known any more, of everything or of one `source`, because its owner erased it. Without it, silence while the recorder was up would read as nothing having happened |  |
| `said.mark` | event | A moment, with a word if there is one. Said again for the same moment, the last word holds. `gone` takes it back |  |
| `said.name` | event | A name for a place, with where it is. It is a label and changes nothing that is worked out |  |
| `said.wrong` | event | A stretch of time that Aniki got wrong, by its kind and its beginning. `wrong` is false when that is taken back |  |
| `said.verdict` | event | The owner's word on a sentence of Aniki's. `of` names what it rests on, `says` is the sentence. `verdict` is `right`, `wrong`, `leave` for not looking into it any more, or missing when that is taken back |  |
| `said.question` | event | Two daily numbers that the owner wants to see tested together, with the days between them and the direction. `gone` takes it back |  |
| `made.forecast` | event | What Aniki expected, written before its time and never changed. It is no reading. `side`, `view`, `from` and `to` say which version and which dates, and `all` holds one row for each method |  |
| `made.review` | event | What Aniki gathered at the end of four weeks, never changed afterwards. It is no reading |  |
| `made.looked` | event | That a forecast was on the screen before its time, so that its score can be kept apart. It is no reading |  |
| `phone.device` | snapshot | Model, Android version, vendor version, security patch |  |
| `phone.sensors` | snapshot | Every sensor the phone lists, with its limits |  |
| `phone.installed` | import | Apps with version and update time; shows when an instrument changed |  |
| `phone.settings` | event | Brightness, font size, dark mode, do-not-disturb and similar settings |  |
| `phone.clock` | event | Time zone changes and corrections of the clock |  |
| `phone.light` | series | Light falling on the phone, while the screen is on and once a round | light (lux) |
| `phone.pressure` | series | Air pressure, once a round | pressure (hPa) |
| `phone.temperature` | series | Air temperature, on phones that have the sensor | temperature (°C) |
| `phone.humidity` | series | Relative humidity, on phones that have the sensor | humidity (%) |
| `phone.hold` | series | How the phone is held and moves while the screen is on, per minute | x (m/s²); y (m/s²); z (m/s²); spread (m/s²); change (m/s²); samples (count) |
| `phone.walk` | series | The phone's full movement for a minute of a walk, fifty times a second | x (m/s²); y (m/s²); z (m/s²) |
| `phone.steps` | series | Steps counted by the phone since it last started | steps (count) |
| `phone.near` | series | Something close to the screen: an ear, a pocket, a table | distance (cm) |
| `phone.screen` | event | Screen on, screen off, unlocked |  |
| `phone.battery` | series | Battery level and what drains it | level (%); temperature (°C); voltage (mV); current (mA); plugged (0 no, 1 mains, 2 USB, 4 wireless, 8 dock); screen (0 off, 1 on) |
| `phone.power` | event | Charger, battery saver, deep sleep, heat |  |
| `phone.capacity` | event | What the full battery holds and how often it has been charged, as far as the phone tells |  |
| `phone.audio` | event | What sound goes where: headphones, speaker, calls, volume. Never the sound itself |  |
| `phone.network` | event | Wi-Fi or mobile, and which Wi-Fi |  |
| `phone.cells` | event | Mobile cells in reach |  |
| `phone.operator` | event | The country of the mobile network that the phone is on, the country and the provider of its SIM, and whether it is `roaming`. What the phone doesn't name is missing |  |
| `phone.bluetooth` | event | Bluetooth devices that connect and disconnect. `charge` is how full the device is, 0 to 100, and is missing where nobody knows. It is told in one more entry a minute after a device joined, and as last known when it goes |  |
| `phone.wallpaper` | event | The `number` that Android gives the wallpaper, which is another one for each, and up to three main `colours`. Stored when the number has changed; the one that was there first is no change. Nothing is stored while it changes on more than 10 of 28 days |  |
| `phone.alarm` | event | `at` is when the next alarm clock is set for, `by` the app that set it. Without `at`, none is set. Stored when it changes, so its own time is when it was set, or when the one before it had rung |  |
| `phone.light_day` | import | For how long the lit screen was in how much light on one day, as Android counted it while its automatic brightness was on. `bounds` are the lower ends of the steps in lux, `seconds` the time in each. A day without any is missing |  |
| `phone.car` | event | `is` says whether the phone is on a car's screen: no, screen, or built_in for Android Auto that runs in the car itself. Stored when it changes |  |
| `phone.paired` | event | The Bluetooth devices that the phone is paired with, each with its name, address and Android's number for its kind. Stored when one joins or goes. Nothing is stored while Bluetooth is off |  |
| `phone.apps` | import | Which app and screen came to the front, to the millisecond |  |
| `phone.app_totals` | import | How long each app was in front in one stretch, as Android counted it. `span` is day, week, month (30 days) or year (365 days), `until` its end, `rows` hold an app and its milliseconds. Stored at the beginning of the stretch. Never mixed with what Aniki saw itself. |  |
| `phone.screen_totals` | import | How often the screen went on and for how long in one stretch, and how often the lock was gone and for how long, as Android counted it. `span` is day, week, month (30 days) or year (365 days), `until` its end. What Android has no total of is missing. Stored at the beginning of the stretch. Never mixed with what Aniki saw itself. |  |
| `phone.app_data` | import | How many bytes each app received and sent in one stretch, as Android counted them. `rows` hold an app, `mobile` or `wifi`, the bytes received and the bytes sent. What was sent and to whom isn't known. |  |
| `phone.app_sizes` | event | `free_mb` is what is free on the phone. `rows` hold an app, its own size, its data without the cache, and its cache, in MB. Only apps that are new here or have moved by over 5% and 10 MB since they were stored last |  |
| `phone.diary` | import | Android's own battery diary: screen, app in front, charger, sound, camera and torch in its own words, and what each app took from the battery |  |
| `phone.calls` | import | The phone's call list |  |
| `phone.contacts` | event | A name in the phone's contacts and the `numbers` that are its own, only of people that a call, a text or a notification came from or went to. A number that stands under two names is left out, because it may be a shared line; if it was this name's alone before, it stands under `shared`. Stored when it is new or has changed |  |
| `phone.notices` | event | Which app showed something, when, and who wrote. `kind` is what the app says it is. `own` marks the owner's own messages in a conversation |  |
| `phone.notice_words` | event | What notifications said, apart from who and when, so that it can be erased by itself. `of` names the entry in `phone.notices`. One-time codes, passwords and card numbers are taken out |  |
| `phone.notices_gone` | event | How a notification went away, and how many seconds after it came |  |
| `phone.playing` | event | What a player says it plays: when a piece begins, stops and goes on. `at_s` is how far into the piece. `elsewhere` says whether it plays on another device, such as a television, and is missing where nobody knows |  |
| `phone.texts` | import | With whom a text message was exchanged, and when. `way` is `in` or `out` |  |
| `phone.text_words` | import | What text messages said, apart from who and when. `of` names the entry in `phone.texts`. One-time codes, passwords and card numbers are taken out |  |
| `phone.calendar` | import | Calendar events from yesterday to two weeks ahead, stored again when they change |  |
| `screen.pages` | event | One visit to a window: `app`, `title`, `address`, how many `lines` and `letters` were read, `whole` (no if a reading was cut off), `readings`, `taps`, `long_taps` and `scrolls` |  |
| `screen.text` | event | What stood on the screen during a visit, apart from where, so that it can be erased by itself. `of` is when the visit began, which with `app` names its entry in `screen.pages`. `lines` holds each line with the second at which it came. Codes, passwords and card numbers are taken out |  |
| `screen.reader` | event | `what` is started, ended, work, room, battery, objects, paused or resumed. `app` and `sign` where an app is the reason, `seconds` for how long resuming took |  |
| `screen.typed` | event | A text as it stood when you had finished with it. `app`, `of` as in `screen.text`, `text`, and `into`, the field's hint if it has one. Password fields are left out, and codes, passwords and card numbers are taken out |  |
| `screen.keys` | event | When letters came and went, without the letters. `app`, and `changes`: three numbers each, for milliseconds since the first change, letters that came and letters that went |  |
| `phone.moves` | event | When the phone began to move and when it came to rest, and what gave it away |  |
| `phone.location` | series | Where the phone was | latitude (°); longitude (°); accuracy (m); altitude (m); speed (m/s); provider (1 satellite, 2 network, 3 fused, 4 passive) |
| `phone.photos` | import | When the owner took a photo or a video, where as far as the camera wrote it down, and how long a video is. Of the picture itself nothing is kept |  |
| `world.weather` | import | A day in the city that was nearest: `low`, `high`, `night` (from ten to six before that day) and `dew_point` in °C, `rain` in mm and `rain_hours`, `pressure` and `pressure_range` in hPa, `gust` in m/s, `sun` in MJ/m², `cloud` by day in %, `pm2_5`, `pm10`, `ozone` (the highest mean of eight hours) and `no2` in µg/m³, and the highest `uv`. Worked out by tools/weather.py from models of weather and air, not measured where the phone was |  |
| `phone.recordings` | import | When the owner made a sound recording. `length_s` is how long it is in seconds, `app` what it was made with. Its time is when the file was last written, or when it came into the phone's list if that was earlier. Of what was said nothing is kept |  |
| `file.chat` | import | Who wrote when, in a conversation that a chat app wrote out. `with` is the other one of two, `chat` the name of a group, `own` marks the owner's messages |  |
| `file.chat_words` | import | What those messages said, apart from who and when. `of` names the entry in `file.chat`. One-time codes, passwords and card numbers are taken out |  |
| `samsung.export` | event | An export that was read: when it was made, how many rows of each kind it held, and what could not be read |  |
| `health.*` | import | One stream per Health Connect record type, with the app that wrote each record | |
| `samsung.*` | import | One stream per kind of data in Samsung Health's export. `columns` holds a row under Samsung's own names, `detail` the text of the files it points to | |
| `guna.*` | import | One stream per kind of entry in Guna. Each version of an entry is stored, withdrawals as well. `payload` holds what was entered, under Guna's own names. Medicines come as numbers | |
