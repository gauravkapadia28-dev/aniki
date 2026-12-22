# What Aniki stores

Written from `Streams.kt`; change it there. Times are UTC milliseconds with the local offset beside them.

| Stream | Kind | What it is | Numbers |
| --- | --- | --- | --- |
| `recorder.start` | event | The recorder started: why, which app version, and what ended the last run |  |
| `recorder.source` | event | A source changed state: working, waiting for a permission, missing, off or failing |  |
| `recorder.rates` | event | Readings an hour per sensor, with the screen on and with it off |  |
| `recorder.note` | event | Anything the recorder had to work around |  |
| `phone.device` | snapshot | Model, Android version, vendor version, security patch |  |
| `phone.sensors` | snapshot | Every sensor the phone lists, with its limits |  |
| `phone.installed` | import | Apps with version and update time; shows when an instrument changed |  |
| `phone.settings` | event | Brightness, font size, dark mode, do-not-disturb and similar settings |  |
| `phone.clock` | event | Time zone changes and corrections of the clock |  |
| `phone.light` | series | Light falling on the phone | light (lux) |
| `phone.pressure` | series | Air pressure, mean of ten seconds | pressure (hPa) |
| `phone.temperature` | series | Air temperature, on phones that have the sensor | temperature (°C) |
| `phone.humidity` | series | Relative humidity, on phones that have the sensor | humidity (%) |
| `phone.motion` | series | How the phone lies and moves, per ten seconds | x (m/s²); y (m/s²); z (m/s²); spread (m/s²); change (m/s²); samples (count) |
| `phone.steps` | series | Steps counted by the phone since it last started | steps (count) |
| `phone.near` | series | Something close to the screen: an ear, a pocket, a table | distance (cm) |
| `phone.screen` | event | Screen on, screen off, unlocked |  |
| `phone.battery` | series | Battery level and what drains it | level (%); temperature (°C); voltage (mV); current (mA); plugged (0 no, 1 mains, 2 USB, 4 wireless, 8 dock); screen (0 off, 1 on) |
| `phone.power` | event | Charger, battery saver, deep sleep, heat |  |
| `phone.audio` | event | What sound goes where: headphones, speaker, calls, volume. Never the sound itself |  |
| `phone.network` | event | Wi-Fi or mobile, and which Wi-Fi |  |
| `phone.cells` | event | Mobile cells in reach |  |
| `phone.bluetooth` | event | Bluetooth devices that connect and disconnect |  |
| `phone.apps` | import | Which app and screen came to the front, to the millisecond |  |
| `phone.calls` | import | The phone's call list |  |
| `phone.calendar` | import | Calendar events from yesterday to two weeks ahead, stored again when they change |  |
| `phone.location` | series | Where the phone was | latitude (°); longitude (°); accuracy (m); altitude (m); speed (m/s); provider (1 satellite, 2 network, 3 fused, 4 passive) |
| `watch.device` | snapshot | Model and software of the watch |  |
| `watch.sensors` | snapshot | Every sensor the watch lists, with its limits, and what Samsung's sensor kit offers |  |
| `watch.heart` | series | Heart rate as the watch measures it for itself, or a minute in every round where it shares nothing | rate (bpm); quality (-1 to 3) |
| `watch.beats` | series | The time between heartbeats, from Samsung's sensor kit, each with the time of the reading that carried it. Minutes of beats can hang on one reading; `Beats.kt` puts them in their places. A reading without a beat has no interval | interval (ms); status (0 good, -1 doubtful); rate (bpm); rate_status (1 good, others from Samsung's list) |
| `watch.sweat` | series | Skin conductance, from Samsung's sensor kit | conductance (µS); status (from Samsung's list) |
| `watch.skin` | series | Skin temperature and the air beside it, from Samsung's sensor kit | skin (°C); ambient (°C); status (from Samsung's list) |
| `watch.motion` | series | How the wrist lies and moves, per ten seconds | x (m/s²); y (m/s²); z (m/s²); spread (m/s²); change (m/s²); samples (count) |
| `watch.steps` | series | Steps counted by the watch since it last started | steps (count) |
| `watch.light` | series | Light falling on the watch | light (lux) |
| `watch.pressure` | series | Air pressure at the watch, mean of ten seconds | pressure (hPa) |
| `watch.worn` | event | Watch put on or taken off |  |
| `watch.state` | event | Asleep, exercising or neither, by the watch's own judgement, and since when |  |
| `watch.battery` | series | Battery of the watch | level (%); temperature (°C); voltage (mV); current (mA); plugged (0 no, 1 mains, 2 USB, 4 wireless, 8 dock); screen (0 off, 1 on) |
| `watch.power` | event | Charger, screen and battery saver of the watch |  |
| `watch.clock` | event | How far the watch's clock is from the phone's, measured at each transfer |  |
| `health.*` | import | One stream per Health Connect record type, with the app that wrote each record | |
