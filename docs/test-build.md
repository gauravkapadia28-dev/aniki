# What the first build has to find out

Simulated phones show whether the app works. Whether recording lasts, and what it costs, depends on the real phone and its maker's battery rules, so the first build measures that itself. The *Checks* screen shows the answers, and its report carries them.

| Question | Passes when | If it doesn't |
| --- | --- | --- |
| Does recording keep going? | 7 days with at least 95% covered and no gap over two hours | The gaps say why they happened. Battery rules, or another way of waking up |
| What does Aniki take from the battery? | At most 2% of a full battery a day, by Android's own count once its diary covers a day | The dearest source is held back, then changed |
| What does Samsung Health's export hold? | Heartbeat variability and breathing are in it | What rests on them waits. A short session on the watch can stand in from build 6 on |
| Who writes what to Health Connect? | An answer, no mark | Decides which imports are worth having |
| How much storage does a day take? | At most 2 MB a day | The largest stream is thinned out |

The recorder signs in at every round: each quarter of an hour while the phone is in use or moving, and once an hour while it rests. An hour and a quarter without a sign is a gap, and the recorder looks for its cause: a restart, an update, a permission taken away, a kill by the system, or the owner's own pause.

`core/src/main/kotlin/app/aniki/core/Checks.kt` holds the marks.
