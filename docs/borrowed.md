# What was learned and taken from others

Code is only taken where its licence allows it, and is named here. Facts are named too, so that they can be checked when something changes.

| What | From | Licence | Where it went |
| --- | --- | --- | --- |
| The layout of Samsung Health's export: folders, the line above the heading, the comma at the end of each row, the files with finer detail | [samsung-health-export](https://github.com/v-2841/samsung-health-export) by v-2841 | MIT | `core/…/SamsungExport.kt`, written anew |
| How rows of that export name their detail files, and which column tells versions of a row apart | [samsung-health-to-apple-health](https://github.com/dtony47/samsung-health-to-apple-health) by Elaman Group | MIT | `core/…/SamsungExport.kt`, written anew |
| What Samsung phones do to apps in the background, and the page of settings that stops them | [Don't kill my app](https://dontkillmyapp.com/samsung) by Urbandroid | CC BY 4.0 | `phone/…/PhoneNeed.kt` and the installer's words |
| How to lock files in the age format | Its [description](https://c2sp.org/age), and [kage](https://github.com/android-password-store/kage) as an example in Kotlin | Apache 2.0 or MIT | `core/…/Age.kt`, written anew, and `tools/ledger.py` |
| X25519 in whole numbers | [TweetNaCl](https://tweetnacl.cr.yp.to) by Daniel J. Bernstein and others | Public domain | `core/…/Curve25519.kt`, carried over to Kotlin |
| Test files for the age format | [CCTV](https://github.com/C2SP/CCTV) by the age authors | 0BSD | `core/src/test/resources/age-vectors.zip`, without those for features that aren't used |
| 2048 words that can't be mistaken for one another | [BIP 39](https://github.com/bitcoin/bips/tree/master/bip-0039) by Marek Palatinus and others | MIT | `core/…/Words.kt` |
| The form of finished apps, for taking them apart | [Dalvik executable format](https://source.android.com/docs/core/runtime/dex-format), the Android project | CC BY 4.0 | `tools/ci/dex.py` |
| Weather by the hour (ERA5) and air by the hour (CAMS), for any place | The Copernicus services for climate change and for the atmosphere, laid out by [Open-Meteo](https://github.com/open-meteo/open-data) | CC BY 4.0 | `tools/weather.py` sums them up by the day; the app shows the names on the page of that source |
| The largest cities, with their positions and time zones | [Natural Earth](https://www.naturalearthdata.com) | Public domain | `tools/weather.py` |
