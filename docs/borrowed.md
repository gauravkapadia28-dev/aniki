# What was learned and taken from others

Code is only taken where its licence allows it, and is named here. Facts are named too, so that they can be checked when something changes.

| What | From | Licence | Where it went |
| --- | --- | --- | --- |
| The layout of Samsung Health's export: folders, the line above the heading, the comma at the end of each row, the files with finer detail | [samsung-health-export](https://github.com/v-2841/samsung-health-export) by v-2841 | MIT | `core/…/SamsungExport.kt`, written anew |
| How rows of that export name their detail files, and which column tells versions of a row apart | [samsung-health-to-apple-health](https://github.com/dtony47/samsung-health-to-apple-health) by Elaman Group | MIT | `core/…/SamsungExport.kt`, written anew |
| What Samsung phones do to apps in the background, and the page of settings that stops them | [Don't kill my app](https://dontkillmyapp.com/samsung) by Urbandroid | CC BY 4.0 | `phone/…/PhoneNeed.kt` and the installer's words |
| The form of finished apps, for taking them apart | [Dalvik executable format](https://source.android.com/docs/core/runtime/dex-format), the Android project | CC BY 4.0 | `tools/ci/dex.py` |
