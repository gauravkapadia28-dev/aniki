# What the first build has to find out

Simulated devices show whether the apps work. Whether recording lasts depends on the real phone, the real watch and their makers' battery rules, so the first build measures that itself. The *Checks* screen shows the answers and its report carries them.

| Question | Passes when | If it doesn't |
| --- | --- | --- |
| Does recording keep going? | 7 days with at least 95% covered and no gap over an hour | The gaps say why they happened. Battery rules, another way of waking up, or shorter rounds |
| Does the watch give raw beats all night? | 3 nights of 5 hours or more in which at least 80% of the beats are usable | Other hours, or heart rate from the standard sensor only |
| Which sensors keep reporting with the screen off? | An answer, no mark | Sensors that go quiet are read at every round instead |
| Who writes what to Health Connect? | An answer, no mark | Decides which imports are worth having |
| What does a day cost? | At most 5 MB a day, and at most 5% of the battery by Android's own count under *Settings, Battery* | The most expensive sources are asked less often |

A sign of life is written at least every 15 minutes. Twenty minutes without one is a gap, and the recorder looks for its cause: a restart, an update, a permission taken away, a kill by the system, or the owner's own pause.

A beat is usable when Samsung marks it as good. The watch may lose from 80% to no less than 30% of its battery over a night.

`core/src/main/kotlin/app/aniki/core/Checks.kt` holds the marks.
