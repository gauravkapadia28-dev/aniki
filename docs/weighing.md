# Weighing sources: a plan

For E23 and E24. You said yes to both proposals, and both are built.

## What was proposed

Falling asleep and waking should **not** be weighed this way. Only your watch reads your body. Everything on the phone follows the same acts, such as putting it down and turning off the light, so it goes wrong together when you lie awake. A watch can take that for sleep too.

Two smaller places can be tried:

1. **Doubt along a chain** (`judge`): a number that rests on a night or on "this place is home" lists what it rests on, and is judged again when any of it falls. The numbers hardly change today. It is the footing for longer chains.
2. **Being at home** (`learn`): the Wi-Fi, the mobile cells and the charger each answer alone. It runs beside what Aniki does now and changes no number. It may well find that it can't tell, because the charger is a weak third source.

**Your answer:** yes to both. Proposal 2 doesn't wait 28 days.

## What `learn` assumes

| It assumes | What that means for a builder |
| --- | --- |
| Each item is one thing that was so or wasn't | A time such as "fell asleep at" must become a question: "asleep at this moment?" |
| The items don't hang on each other | One item a day, never every five minutes, or it gets far too sure |
| At least 28 items (`LEAST`, unless fewer are asked for) | Any source that answered once counts towards the three, so each of the three must have answered on that many days |
| Three or more groups that look at different things | It trusts `rests`. Any shared name there makes two sources one, so it can name a shared cause as well as a stream |
| Errors come apart | With three sources this **can't be checked** from their answers. It has to be argued from how they read |
| Each source is as good on one day as on another | A new watch or phone, or a move, breaks it. Days that are hard for all of them break the line above |
| Silence says nothing | A watch off at night must have nothing to do with the answer |
| Sources are mostly right, and hang together | It starts from 8 in 10. If a shared truth explains the days no better than chance does, it returns nothing |

## Today's two sources are one

The register gives `fell_asleep` and `woke` two ways, "watch" and "phone". Both read the same sleeps out of `Sleeps.kt`, which has already mixed every source. "Watch" only picks the nights that a watch record touched, and even its time is taken only when the phone's last sign of you doesn't contradict it. So these are one conclusion under two names. Sources to be weighed must read their streams by themselves, without the habits that `Sleeps` learns.

## Falling asleep and waking

The question would be "asleep at this moment?".

| Source | Rests on | Says yes when | Says no when | Goes wrong together with |
| --- | --- | --- | --- | --- |
| Watch sleep: `health.sleep`, `samsung.shealth.sleep`, `samsung.health.sleep_stage` | The watch's movement and pulse | A record covers the moment | Worn (there are beats) and no record covers it | The watch pulse. The same night, twice |
| Watch pulse: `health.heart_rate` | The same watch | The pulse is below your usual waking level | It isn't | The watch sleep |
| Phone use: `phone.apps`, `phone.screen`, `phone.notices_gone` (opened), `phone.texts` (out) | Your hand on the phone | It listened and saw no use | Use near the moment | Every phone row below |
| Movement: `phone.steps`, `phone.moves` (sign `movement`), `health.steps` | The phone's or the watch's movement | No steps or move | Steps or a move | Phone use. `health.steps` may be the phone's own count |
| Charger: `phone.power` | Plugging in | Can't say | Plugged in or out near the moment | Phone use, the same act |
| Room: `phone.light`, `phone.near` | The light sensor | Dark | Bright | Phone use: light is read while the screen is on, else once a round |
| Sound: `phone.audio`, `phone.playing` | What plays | Can't say: it plays on after you sleep | A piece is changed or started by hand | Phone use |
| Your entry: `guna.sleep`, `said.wrong` | You | Your entry | Your entry | Nothing, but only the version with what you enter may read them |

`health.heart_rate_variability`, `health.respiratory_rate`, `health.oxygen_saturation` and `health.skin_temperature` come from the same watch and add no witness.

**How to tell that an answer is right:** on the phone there is mostly no way. `said.wrong` only says that a whole sleep was wrong. `guna.sleep` is your own report. So a builder tests on invented people, whose truth is known.

**Does `learn` fit?** No. Three groups can be named (watch, phone use, light), but:

- Lying awake and still in the dark fools phone use and light at once, and often the watch.
- Near the true moment all of them err more, so errors come together on exactly the items that matter.
- With three sources, `learn` would not notice either, and would say "sure".

## Being at home

The question is "is the **phone** at home at this moment?". A phone left behind makes every source wrong about its owner, so the question is not about you.

| Source | Rests on | Says yes when | Says no when | Goes wrong together with |
| --- | --- | --- | --- | --- |
| Wi-Fi: `phone.network` | The router's address | On a router of home | On mobile, or on another router | Positions from the network |
| Cells: `phone.cells` | The mobile radio | The registered cell is one of home | Another cell | Positions from the network. Also yes just round the corner |
| Charger: `phone.power` | Plugging in | Plugged in | Not plugged in | Nothing much, but weak by day, and yes at any other desk |
| Devices: `phone.bluetooth` | A device that stays at home, if there is one | It connects or is connected | It isn't | Nothing much |
| Positions: `phone.location`, `phone.moves` | The satellites, or Wi-Fi and cells | Near home, and no move since | Elsewhere | Wi-Fi and cells |
| Your entry: `said.wrong` | You | | A stay was wrong | Only the version with what you enter |

Positions from the network are made by Android out of Wi-Fi and cells (that is how Android works, not something in this code). `phone.moves` leans on the Wi-Fi too (`Places` watches for a Wi-Fi that goes). Satellite positions indoors are rare. So positions are left out.

**Does `learn` fit?** Only just. Wi-Fi, cells and charger read different things, and their errors are mostly apart. Two faults remain:

- Which router and cells are home has to be learned from where the nights are. If that is wrong, all are wrong together. Each source must learn it from its own stream.
- The charger says little by day, so the check leans on Wi-Fi and cells, and two sources can't show which is wrong.

## Proposal 1: `judge` on the chains that exist

`Figures` used to multiply: a night number by the sleep's certainty, a home number by the stay's certainty and by how sure it is which place is home. Now each chapter calls `judge` once with these inferences, and every number takes `sure` and `rests` from it.

| Inference | `sure` | Rests on |
| --- | --- | --- |
| A sleep | its certainty | nothing |
| A stay | its certainty | nothing |
| "Place N is home" | what `Roles` says | nothing: it holds by most nights, and `judge` needs all grounds to hold |
| A night number | 1 | its sleep |
| A home number's stay | 1 | the stay and "place N is home" |

`before` is 0, so it gives the same result as before to within the noise of its thousand versions. Names are built from kind and start, so they don't move. Two things to do with it:

- `Roles` leaves out sleeps and stays that you have called wrong, so what rests on them is judged again, and so is which place is home.
- The register version went up for the methods that read these numbers. `Chronicle.VERSION` went up, so all chapters are worked out anew.
- A walk, a call and the like are not in the table. They keep their own certainty.

`learn` and `weigh` are not used here.

**Tests:** invented chains with a known truth come out as sure as they are right. A sleep called wrong takes its numbers with it and leaves all others exactly as they were. The version alone does not change. `NightTest` stays within its time.

## Proposal 2: being at home, beside the rest

`AtHome` in the engine. It changes no number. The line stands under "What Aniki understands", with the places.

**When it says something**

- A source says where home is once it has seen three nights and was at one place on most of them, counting its latest 14. The nights are the sleeps you haven't called wrong. They say when, and each source finds where from its own readings.
- From then on the line says who says what, such as "The Wi-Fi and the mobile cells say home, the charger can't tell." It is about the phone and not about you.
- A percentage, and how often each source is right, come as soon as `learn` gives an answer. Each of the three must have answered on 14 days (`learn` takes the least number as a parameter; 28 stays for everything else). Until then the line says that Aniki can't say yet how sure it is.

**How it reads**

- Home for the charger means that it was plugged in on most nights. From then on, plugged in says home and not plugged in says away. The weighing takes both. The sentence says "can't tell" for not plugged in, because by day a phone is mostly not plugged in at home either. A charger that isn't used at night can't tell.
- One item a day, at an hour that is set by the date and by no source, from the last 200 days.
- A source is silent when its own source was not listening. It is also silent where a left-out place hides the router: `phone.network` then says Wi-Fi without a router, and `phone.cells` is not written, so the last cell is not held on to. That holds until the phone is next on a Wi-Fi whose router it may know.
- What the charger does isn't known after the recorder starts again until the phone is next plugged in or out.
- When two of the last three nights were both at one other place, that source can't tell, and there is no percentage. It may be a move or a while away, and nothing tells them apart. Without this, it was far surer than right in the first week in a new home.
- The answer is `Learnt.sure`. A separate `weigh` with the same records would take them as certain and be too sure, so it is not called.
- Using it for a number needs your yes again.
- With location refused there is no Wi-Fi address and no cells, so it says nothing of them and gives no percentage. It does not fill that gap.

**Tests**, on invented people (`Invented.radio`):

- Calibrated at 14, 28, 60 and 200 days.
- A cell that also covers a place near home where somebody often is, night work, a move, a router that is off: still no surer than right, or nothing.
- Everything refused: nothing is said. Two sources only: no percentage.

**How often it says something** (invented people): at 14 and 15 days of recording hardly anybody has a percentage, because one silent day is one too few. At 16 days about 6 in 100 have one, at 28 days about 30, at 60 about 60 and at 200 about 95. The plain line comes from the fourth day or so.
