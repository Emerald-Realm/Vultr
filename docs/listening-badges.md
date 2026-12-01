# Listening badges and profile

Levels now follow completed listening hours, with level 1 at one hour and a maximum of level 1,000. Total listening time continues beyond the cap. Experience measures accumulated listening toward 1,000 hours. Completed books remain a separate lifetime statistic and do not award experience.

Badges unlock at 1, 3, 5, 10, 20, 35, 50, 75, 100, 150, 250, 400, 500, 750 and 1,000 hours. An earned badge can be selected independently of the current level. When no choice has been saved, the highest earned badge is displayed. Before the first hour, the first badge appears as a locked placeholder. Invalid or unearned saved selections fall back to an earned badge.

The achievement picker uses hour-labelled source artwork, with grayscale locked badges and disabled selection. All other placements use plain artwork. Profile photo upload controls have been removed from both interfaces; old image fields remain readable for datastore compatibility and are no longer displayed. Library badge colours follow the selected badge; every row of milestones runs pink, blue, orange. The level pill uses 10 dp side padding, a 6 dp text-to-badge gap and a 16 dp plain badge beside 12 sp text.

A celebration bottom sheet presents new achievements with a brief confetti animation and an option to display the new badge. Existing listeners receive one catch-up sheet for their earned badges. Acknowledgement is persisted, so the sheet does not repeat after restart. Listening and badge selection continue to use the existing durable aggregate and profile stores.

The profile and Library headings share the same type size and weight. Today, Week, Month and Year tabs remain. The chart shows period totals, explicit minutes or hours, distinct axis ticks and selectable bars. Today uses a daily total because stored history does not contain hourly attribution. Sharing uses the selected plain badge, lifetime book and experience counters, and listening hours/minutes for the selected period.

## Verification

Settings and Library host tests passed (26 tests, zero failures), including every badge boundary, completed-hour rounding, the level cap, uncapped listening totals, selection fallback, acknowledged celebrations and chart axis scaling. Android visual and export checks are recorded in the ignored local verification artifacts.

Signed 1.9/code 14 APK and AAB builds passed signature verification. The release installed over code 13. Visual checks covered the picker’s hour-labelled and grayscale badges, saved blue badge and matching Library pill after restart, the celebration sheet, profile and chart layout, and the plain-badge sharing card saved through Android’s document picker. All 30 badge PNGs were confirmed in the final APK.
