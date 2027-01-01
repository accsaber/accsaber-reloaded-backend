# Missions

Daily and weekly objectives, tailored per player. Targets come out of your skill per category, top AP, "AP for one gain", recent streaks and plays, and the actual leaderboard on the picked map. Before touching any constant in here, remember the score curve goes near-vertical above 99%, it's really easy to ask someone for nonsense up there.

Event, community and clan missions are in here too, as they run on the same code.

---

## 1. The flow

It starts in `MissionAssignmentService`, in one of three ways:

- daily cron (4am) and weekly cron (Monday 4:05am), both in `MissionRolloverScheduler` - expires whatever nobody finished in that pool and rolls again for everyone with a score in the last 90 days (`accsaber.missions.assign-active-days`)
- login - fills daily/weekly if you have none for the current cycle
- manual regen (admin/debug) - voids what a player has and re-rolls just them

For each player it builds a `MissionAssignmentContext`, then:

- daily: 2 missions. The first one comes from the "guaranteed doable" templates if there's any, the other one from the rest, both weighted by `MissionTemplate.weight`. It tries to not repeat categories.
- weekly: one mission per category you've played, no template twice, and one random slot is forced to extreme. Weekly ignores `weight` though, it just shuffles the templates.

Then `MissionBuilderService` makes the mission:

1. picks a template and a category (never overall)
2. puts the whole roll into a `MissionRequest`
3. `MissionTargets.targetFor` gives it to the class for that type: `MissionMapTargets`, `MissionSnipeTargets`, `MissionStreakTargets`, `MissionScoreTargets` or `MissionPlayTargets`. Plain counts and the XP goal it does on its own
4. that class gives back a `MissionTarget` with the final band, the XP boost and the target fields
5. you get a `UserMission`, or `null` with the reason in `LAST_FAIL_REASON` (only logged at debug) and another template gets a try

`MissionPoolCache` gets loaded once per rollout and everyone shares it: templates, poolable items, the WR per map and the most and least played map per category. Don't query templates or items from inside a build method.

What a build can read from the context:

- `skillByCategoryId` - `skillLevel`, `topAp` and `rawApForOneGain` per category
- `rankedPlaysByCategoryId` - the cross-category lift uses it to cool things down the more you've played the target category

### Bands

- `pickBand` rolls 30/40/25/5 (easy/medium/hard/extreme), for dailies and for the weekly slots that aren't forced.
- `XP_IN_WINDOW` goes to easy or medium, coin flip. The map of the day is always easy and `TRAILING_PB_ON_MAP` only gets built on extreme.
- `ACC_ON_MAP` and `AP_ON_MAP` mix the rolled band with one that comes from how much your score on that map is worth to you (`weightedAp / maxWeightedAp`), 60% rolled and 40% yours. This stops "you 99%'d this map, here's an extreme for +2 AP". A forced band never gets mixed.
- `PB_SPECIFIC_MAP` drops to easy when you have no score on the map, as just completing it is already a PB.

### Your pace

Anything that's just a count (play n, scores n, no pause, latest batch, 115s, playtime, no restarts) and `STALE_PB_N` ask for a share of what you usually do, 0.5/0.8/1.3/2 times it (`MissionPace`). With fixed counts a grinder was done before warming up, while someone who plays two maps a day had no chance.

- "usually" is the median of your days with something on them, out of the last 30. Weeklies use weeks, out of the last 4. The current one is left out as it isn't over yet
- everything is read from your own history: score rows for plays, PBs and XP, recorded plays for the rest
- with less than 2 of those days you just get the template minimum
- plays, 115s, playtime and the daily PBs only count your usual up to half of `target_count_max`, so extreme tops out right at the max and the other bands stay under it. The weeklies stop at 8/12/20/30 plays in a category, that's like an hour and a half on extreme. We don't wanna overwhelm people, and someone doing 5 hours of tech a week could've been asked for 10
- `target_count_min` and `target_count_max` are just the limits. For 115s they count plays and for playtime they're minutes
- "Everyone sets scores", the clan one, does this per member too, always on easy or medium

We went for about 75/55/35/15% of the people who played that day or week finishing it, in every tier, and checked it against old scores from prod. PBs on your own pace came out higher though, more like 85/70/50/25%.

---

## 2. The mission types

### On a map

- **ACC_ON_MAP / AP_ON_MAP** - the full map pipeline (next section). The acc one turns the AP into an accuracy at the end, the AP one keeps it.
- **PB_SPECIFIC_MAP** - same pipeline, plus up to 30% more XP if the PB you have to beat is recent (`pbFreshnessBoost`, gone after 180 days). With no score on the map, the target, the caps and the XP all use easy. The map was still picked with the rolled band, so you can get a strong map with a chill ask.
  - with `popular` true it skips the pipeline and uses the ranked map that the most top 400 overall players set a score on in the last 7 days, one per category. It counts players, as with plays it'd always be the same old farm maps.
  - with `popular` false it's the one those same players haven't touched in the longest. In a normal week 50 to 100 maps per category get nothing from them, going by player count would just be a giant tie. A map that just got ranked counts as played that day, or new ones would get picked right away.
- **COMEBACK_PB** - a random score of yours older than a year, just get a new PB on it. No target AP and no pipeline. The band only decides the XP and comes from `rawApForOneGain` (under 600 easy, under 950 medium, hard above that).
- **NEAR_PB_ON_MAP** - get close to a PB from your best 100 that's at least `days` old. How close is a share of what the PB missed (25/15/10/7%, never under 0.05%), so on a 96% PB that's 1% on easy and 0.28% on extreme. On prod, half of the completed plays that weren't a PB were within 8% (56 plays from 12 players, December 2026).
- **SNIPE_PLAYER_ON_MAP** - has its own section below. With `days` set it turns into the take it back mission: someone near your skill went over your score in that many days, and you get their score as it is with no calibration.
- **STREAK_ON_MAP** - picks the map first, then looks at the 115 streaks you get on maps of that complexity (3-wide buckets, `ComplexityBand`), so your easy-map streaks don't make a hard map impossible.
  - the reference is the map's own top 5 streaks, `0.6 * avg + 0.4 * max`
  - you never get asked for more than your own streak + 1, or for less than 3
  - if you can't do 3 on maps like that one it tries another map, 6 tries
  - if you have no streaks at that complexity it takes your category streak and shrinks it the harder the map is (0.95 down to 0.35)

### On anything in the category

- **PLAY_N_MAPS** - just a count, no map picked. Partial attempts count unless you set `requirePass`.
- **SCORES_N** - n PBs. The daily stops at 1/2/3/5, as the other dailies stop at 3/5/8/12 plays and you get around 6 PBs every 10 plays. It used to go up to 20, more PBs than the plays we ask for.
- **BATCH_PLAY_N** - play maps from the latest batch. "Latest" is checked when you play, so it follows a new release, and whatever you did on the old batch stays. `requirePb` makes it PBs only, `requirePass` (the daily has it) makes it passes only.
- **XP_IN_WINDOW** - the score XP of your usual day times the band multiplier (0.50 easy, 0.75 medium), never under 100. Every XP source counts, other missions too. It used to be your total XP / 365 and that only ever goes up, so people with every map done got goals way over what they can do in a day.
- **STREAK_N_IN_CATEGORY** - n scores with a streak, 1 to 5 of them depending on how many PBs you usually get. Then it takes your nth longest streak of each of your last 12 weeks and asks for one you'd reach in 70/40/15/5% of those. Weeks with less than n scores count as 0. Under 3 active weeks it's one score, off your category streak times 0.7/1/1.3/1.6. Nothing under a 3 streak gets built, so under 600 AP you'll barely see this one.
- **STALE_PB_N** - go over an AP line on n maps where your PB is at least `targetDays` old. You don't have to PB them, and maps you never played don't count.
  - the days depend on how many old PBs you have. Out of your best 100 in the category we take the 30 oldest, and the newest of those 30 is your limit (never under `days`, which is 14). It used to be 30 and 60 for everyone with new maps in, so you had like 200 maps to choose from
  - the line is a percentile (80/60/40/20) of those same 30, and with less than 5 you get another mission. Don't take the 30 oldest of everything, a top player's are so weak that 3 out of 4 of their recent PBs already go over the extreme line
  - the count follows your PB pace in that category
  - a map only counts once. A recent PB rules it out, and so does an earlier play over the line since you got the mission
  - the clan one has `requirePb` and that one's still the old way: same `days` for everyone and new maps count. It only checks for PBs, or your own tries before the PB would use the map up
- **NO_PAUSE_N** - n plays with 0 pauses. ScoreSaber doesn't send pauses, so if its copy of the play gets here first we only find out later. `ScorePausesKnownEvent` is for that and only this type listens to it. The play has to be newer than the mission, as an import can fill in the pauses of a play from last year.
- **SNIPE_PLAYER_N_MAPS** - snipe one player on n maps. They're one of the 25 closest to you in skill and have to be ahead of you on at least 6 maps. `clanmate` keeps it inside your clan. Only the PB that goes over them counts, improving a map you already lead does nothing.
  - who and how many comes from the same place. For each of those 25 we look at how many maps you sniped them on in each of your last 12 weeks (last 30 days on the daily), and n is what you'd reach in 75/50/20/5% of them
  - anyone where that's 0 is out, and if that's everyone you get another mission. Easy is the picky one, only about 6 in 10 rolls find somebody
  - it was 1/1/2/3 maps on a random one of them, and whoever got someone they never snipe just had a dead mission for the week
- **NEW_TOP_PLAY_N** - get a PB into the top n of a map's leaderboard, any map of the category. You can't be in that top n already, going from 8th to 7th isn't a new top 10. First scores count.
  - n comes from your last 12 weeks. For every spot we count the weeks where you got a new score in there, and you get the best one you'd reach in 75/55/30/5% of them. AP isn't part of this at all
  - `targetRank` is that n and `targetCount` is how many maps, which is nearly always one. People who take a #1 every week can't go any higher, so they get more maps instead (with just one, 73% of them had extreme done)
  - under 3 active weeks you get another mission, and same if you'd need to go past the top 500. On easy that's about 1 in 5 rolls
- **PB_ACC_GAIN** - beat any PB by a step of accuracy. It comes from the last 50 times you improved a PB in that category: 75/50/25/10% of those were at least that big. Never under 0.05%, and you need 5 of them. `targetAcc` is that step here.
- **PB_ABOVE_THRESHOLD** - retired in V229, `STALE_PB_N` took over. The type stays for the rows that were open and for the old stats, but nothing rolls it anymore.

### The ones that read plays

These use the `plays` that plugin v1.2.3+ sends, so quits and restarts are in there too. Only ranked maps, and only plays that ended after you got the mission.

`PluginSubmitService.submit` publishes a `PlaySubmittedEvent` after the score step, `MissionPlayListener` gets it on `taskExecutor` and `MissionPlayEvaluator` says what the play is worth. A play the plugin sends twice is stored and announced once. The listener locks your open play missions first, because queued plays can all come in at the same time.

- **CUTS_115_N** - 115s over every play, quits included. The target is your median 115s per completed play in the last 14 days times the plays you'd be asked for on your pace, rounded to 10. Needs 3 plays.
- **PLAYTIME_IN_WINDOW** - minutes on the daily/weekly template and on the response, seconds on the row. `MissionMapper` converts it back. A play adds how far you got, capped at the length of the map. Stops at 30/50/80/120 minutes on the daily and 25/40/60/95 on the weekly. It asked someone for 340 minutes of tech in a week once, and half the people play under 15 in a category.
- **NO_RESTART_STREAK_N** - n completed plays in a row. The pace here is your longest run of the day. Anything that isn't a completion puts it back to 0, except a play with no `endType`, that one does nothing.
- **MIN_CUT_ON_MAP** - nothing under a cut on some part of a map. `section` says which part:
  - `whole` - the 2nd, 3rd, 4th or 6th lowest cut of your PB. It was the lowest up to the 4th before, and more than 1 in 3 of the best players got extreme within three tries
  - `first` - the first 10 notes, with the lowest cut in there or the 2nd, 3rd or 4th
  - `last` - the last 10, 20 or 30 notes, with the lowest cut or the 2nd, 4th or 5th. No 6th here, you have to go through the whole map every try just to reach the part that matters
  - `worst` - the 20 notes in a row that people cut the worst, from the latest completed play of up to 100 players. Same cut as `first`. Needs 5 of those players and a known tempo, because the description tells you when it starts and ends
  - the cut is always between 100 and 114
- **ACC_FLOOR_ON_MAP** - never go under an accuracy. It only counts from full multiplier on, or your first few cuts would decide it. The floor is your PB minus 12/5/0% of what it missed, and on extreme it's 8% over your PB. It was 60/40/25/10% under and pretty much everyone got it, even on extreme it was 8 in 10 within three tries.
- **HALF_PB_ON_MAP** - beat your PB's average cut on one half. Easy and medium get your weaker half, hard and extreme the better one.
- **TRAILING_PB_ON_MAP** - be under the final acc of your PB at halftime and still beat it. If your PB is a 99.18 you need 99.17 or less there. We used to ask for less than what the PB had at halftime, but that can be way over the 99.18 and then you were never really behind. Only on extreme, and only on maps where your PB was behind at halftime too. 17% of the PBs on those do it, on the rest it's 2%.
- **NOTE_GROUP_ACC_ON_MAP** - your average on one of your 3 weakest patterns of the map, from `WEAK_SPOT_PATTERNS`. They're the same patterns coACCh reads (`ChartPattern`). Weak means you lose more on it than on your other notes, after taking off what the map makes hard for everyone, and the order is by how much it cost you in total. Needs 15+ notes with the pattern, 15+ without it and a known tempo. If nothing on your PB is weak the build fails too, which happens a lot on true acc. Streams, resets and odd rhythms aren't in it cause doing bad on those is mostly luck.

Everything from `MIN_CUT_ON_MAP` down needs a PB you set with a plugin version that sends plays. PBs with Faster Song or Super Fast Song don't count. If you have none the build fails and you get another template. The notes, pattern, cut and average are in `user_missions.note_target` and get sent as `noteTarget`, the acc floor and halftime ones use `targetAcc`. `MissionType.isRolledOnly` keeps the ones a template can't have fixed in daily and weekly.

### The fixed ones

These never get rolled. The target is fixed in `event_targets` and none of the skill math runs, so they only go in the event, community and clan pools (`chk_mission_templates_fixed_target_types`). If you want one as a daily, take it off that constraint and off `MissionType.hasFixedTarget`, then give it a target in `targetFor`.

- **STREAK_SUM_N** - adds up the 115 streak of every score, partial attempts too. You can grind it on one easy map, which is fine for an event but a daily would need a cap per map.
- **SNIPE_RIVAL_ANY_MAP** - a PB that's above any of your rivals on that map. It doesn't check that you were below them before, so a weak rival makes it free.
- **AP_GAIN_OVERALL** - overall AP gained, in `progressAp`. Do not take out the `isActive()` check! A worse score still fires the event but recalculates nothing, so we'd read the last gain again and credit it again, forever. Reweights don't count, they never fire it. There's no "AP for one gain" on overall, so a daily one would need something else to calibrate on.
- **PB_RANKED_BEFORE_N** - PBs on maps ranked before a date, plus `rankedAfter` if you want a window ("ranked in 2026"). It's the date we ranked it, we don't store when it went up on BeatSaver. It's also a bit noisy on really old rows. The plugin makes its playlist out of `targetRankedAfter` and `targetRankedBefore`, though the version that's out right now (December 2026) only reads the before one.
- **CAMPAIGN_COMPLETE_N** - comes from `CampaignCompletedEvent`, `curatedOnly` for curated ones only. A campaign can go back to in progress when its requirements change, so the same person can complete it twice and that's fine.
- **MISSIONS_COMPLETE_N** - your own daily and weekly clears. No other pool counts, or it'd feed itself.
- **DISTINCT_MAPS_N** - clan only. Complete a map nobody in the clan completed in `days` days, PB or not. If two of you play it, the first one we got is the one that counts (`created_at`).
- **SNIPE_CLANMATE_ANY_MAP** - a PB that goes over a clanmate. Going over three of them with one PB is still 1.
- **MEMBERS_PLAY_MAP_N** - clan only. n members pass the map of the day on the same day. The counter is the clan's best day of the week, so 2 on Monday and 2 on Tuesday is still 2. It takes everyone who's in the clan right now, and whoever passed one on any day of that week gets paid.

---

## 3. The map pipeline

`ACC_ON_MAP`, `AP_ON_MAP` and `PB_SPECIFIC_MAP` go through this, in `MissionMapTargets`. It gets 6 tries at finding a map. One whose WR is too far under your top AP doesn't even get in. Four numbers are always easy/medium/hard/extreme.

| Step | What it does | Notes |
|---|---|---|
| `liftedThreshold` | starts from your "AP for one gain" | goes up if another category of yours is 10+ skill ahead |
| `skillAnchor` | what we'd want before looking at the map | a step from there towards your top AP, 10/30/55/85% of the way |
| `mapAwareTarget` | the AP of someone near your spot on that leaderboard | your spot comes from your score, or your skill if you have none. Hard and extreme look further up |
| `blendSkillAndMapTarget` | 30% skill, 70% map | the map weighs more so weak maps don't get inflated |
| `skillFloorFraction` | never too far below the anchor | 0.935 / 0.95 / 0.965 / 0.975 |
| `bandLiftedFloorAp` | has to be a real step over your PB | only if you have one |
| `capExtremeAtTopAp` | keeps it under your top AP | 0.96 / 0.97 / 0.98 / 1.005 |
| `capAtMapRealisticCeiling` | a share of the map's WR, more if you're better | only extreme past about 87 skill can ask for more than the WR |
| `applyLeaderboardDensityDampener` | drops up to 10% when the target is near the WR | hard and extreme only |
| `capAtComplexity` | what you really do on maps this complex | 1.03 / 1.06 / 1.10 / 1.15 times it |
| reject | the target isn't over your PB, or it's too easy | too easy is under 80% of the anchor (easy, medium) or 70% of your top AP (hard, extreme) |

Two of those need a bit more:

- `capExtremeAtTopAp` takes up to 7% more off easy, medium and hard if you're under 70 skill. A 46 skill player shouldn't get told to do 98% of their top AP. It's a smooth curve, barely anything at 60 and it starts to bite under 50. Extreme skips it, as it's the only band that should go past your top AP.
- `capAtComplexity` compares AP with the map's complexity taken out, so it doesn't matter where in the bucket the map is. It reads your top 20 on maps in that bucket, or on the whole category when there's less than 5, once per bucket per player.

### Snipes

`MissionSnipeTargets`, 8 tries at a map. First it works out a window of AP, then looks for someone inside of it who's within 5/8/12/18 skill of you, and picks one of the 3 closest to the target.

- You have a score on the map: from your PB up to the target, which is already a real step over your PB.
- You don't: from `target * floorFraction` up to `target * slack`, with the target being the anchor blended with the map. Without that floor it happily picks "the closest one" even when the closest one is 150 AP short.

Three traps in here (the first and the last one already got us):

- `findSnipeCandidatesAboveBaselineWithSkill` has to stay ordered by distance to the target AP. It only reads 100, so with any other order we get the worst scores of the map and a strong player gets a snipe hundreds of AP under their level. Most maps have more than 100.
- Don't put `floorFraction` on the has-score side. The top of that window is the target itself, so a floor over 1.0 leaves it empty and every one of those snipes fails. Give it `slack` first if you ever want one.
- `snipeDistance` is how far you have to climb and gives up to 1.5x XP (`1 + min(distance / 500, 0.5)`). With no score there's nothing to climb from, so we use the step this band would have asked for over that score (`equivalentClimb`). It used to count from 0 AP and every no-score snipe got the full 1.5x, while an extreme over your own score got 1.148x.

---

## 4. When you play

`MissionProgressService` goes through your open missions, `MissionScoreEvaluator` says how much one score is worth to one mission, and `bankPersonal` or `contribute` puts it where it goes.

- Every type has a `MissionTrigger` (`SCORE`, `PLAY`, `CAMPAIGN`, `MISSION` or `MAP_OF_THE_DAY`) and only gets events of that kind. A type that ends up in the wrong evaluator throws on purpose, as a quiet 0 is just a mission that never completes.
- It also has a `MissionProgressAxis` (`COUNT`, `SECONDS`, `XP`, `AP` or `BINARY`), which says where the progress is stored. A new type won't compile until it has both and is handled in the score evaluator, `targetFor` and `MissionShortfallService`.
- Lowering the target of a live event mission is fine. `EventMissionSettleScheduler` runs every 15 minutes and pays the rows that are already there, oldest `completed_at` first.

### requirePass

`event_targets.requirePass` means it has to be a pass, so no partial attempts and no No Fail.

It's there because Marathon in Alpha's End (20 plays for 200 XP and a tradeable Alpha Crate, no limit) could be done by quitting a map after five seconds, twenty times. No Fail is the same hole. It doesn't stop you from playing the same 90 second map twenty times or from getting a horrible acc, we thought about those and left them out.

- It's per template. Setting it on an event mission does nothing to the dailies.
- XP from other missions skips it, as that's not a play.
- Any new field in `event_targets` has to be deployed before a row has it. Jackson fails on fields it doesn't know and the template won't load.

### Descriptions

The text only says what you have to do. A number that just helps (your PB's average, the acc you have to be under at halftime) gets sent as a field and the site puts it on hover. `TRAILING_PB_ON_MAP` has it in `targetAcc` and the note ones in `noteTarget`.

### Progress bars

Use `progressValue` / `targetValue`. The raw columns depend on the type (`progressCount` / `targetXp` for XP, `progressAp` / `targetAp` for AP), so a bar on `progressCount / targetCount` shows nothing for those.

- Binary types are done in one score. Both values are null and there's no bar to draw. That's not a bug.
- A mission that hasn't started only has `targetValue`. Treat the missing progress as 0.
- `AP_GAIN_OVERALL` also copies itself to `progressCount` / `targetCount`, only for the plugin. It's frozen and only draws a bar if there's a `targetCount` or a `targetXp`. Progress rounds down and the target up, so you never see 5 / 5 on something that isn't done. This can go the day the plugin reads `progressValue`.

---

## 5. Where stuff lives

- `MissionAssignmentService` - cron, rollout, login, the context
- `MissionRerollService` - the 3 swaps a week
- `MissionBuilderService` - template pick, bands, item rolls, building the row
- `MissionTargets` - which class makes the target of each type
- `MissionMapTargets` - acc, AP and PB on a map, and the most and least played maps
- `MissionSnipeTargets`, `MissionStreakTargets` - who to snipe, how long a streak
- `MissionScoreTargets` - the ones that come out of your scores (stale, near PB, new top n, acc gain, snipe a player, take it back, comeback)
- `MissionPlayTargets` - the ones that come out of your plays, note by note
- `MissionTargetService` - math against the map and its leaderboard
- `MissionSkillService` - math against your skill (cross-category lift, streaks, old scores)
- `MissionPace` - how much you usually do in a day or a week
- `MissionCalibrationService` - curve math (AP to acc, complexity range, step over a PB, XP)
- `MissionProgressService`, `MissionScoreEvaluator` - progress and completion
- `MissionPlayListener`, `MissionPlayEvaluator` - the same but for plays
- `MapOfTheDayService`, `MapOfTheDayQueryService` - picks, opens and closes the map of the day, and reads it
- `SharedMissionService` - opens community missions and pays everyone on a shared one
- `EventService`, `EventMissionService` - events, their weeks and the bonus
- `MissionRolloverService` - the seed and when the next rollover is
- `MissionTemplateService`, `MissionQueryService` - template CRUD and the read APIs
- `ClanMissionOpener` and `ClanPace` (in `service/clan`) - open and size the clan ones

### Knobs you'll actually want to tune (🤤)

- **`anchorFraction` (0.10/0.30/0.55/0.85)** - how far towards your top AP we step before looking at the map. First thing to touch if a band feels soft or brutal everywhere. At 0.9 or more the map barely has a say anymore.
- **`EXTREME_BOOST` (1.35)** - extreme's multiplier is the hard one times this. It only moves XP.
- **band multipliers per template** - in the `mission_templates` rows, edit them in SQL. They're XP as well, so a bigger one gives more and asks for the same. On `XP_IN_WINDOW` they're also the target.
- **`bandLiftedFloorAp`** - the step over your PB. Easy is 0.015, or 15% of what's left if that's less, and that's already a real step. Past 0.05 easy feels like hard.
- **`skillFloorFraction` (0.935/0.95/0.965/0.975)** - lower and more lazy maps get in, higher and too many maps get rejected.
- **`snipeBandFraction` (0.93/0.95/0.97/0.985)** - follows `skillFloorFraction`, keep them close.
- **`topApCeiling` (0.96/0.97/0.98/1.005)** - extreme goes a bit over your top AP on purpose. Under 1.0 it's "match your best", and we have hard for that.
- **`mapWrFloorForBand` (0.80/0.86/0.90/0.94)** - how far under your top AP a map's WR can be. Lower means more easy maps for strong players.
- **`floorFraction` (0.95/0.97/0.99/1.01)** - how far under the target a snipe can be. They look high but the target is already "one real gain", so anything well under it isn't worth sniping. Lower them and "snipe an 850 when you gain at 1040" comes back.
- **`slack` (1.00/1.01/1.03/1.04)** - how far over the target. Has to stay above `floorFraction` or that band can't ever get a snipe. If snipes feel too rare, touch this one or `MAP_RETRIES` and leave the floor alone. On dev, 8 tries find one 51/64/68/68% of the time, and a floor of 0.93/0.95/0.96/0.97 only got that to 53/65/70/71%. A failed snipe just turns into another mission.
- **`pickBand` (30/40/25/5)** - past 10% extreme people get visibly frustrated in the feedback channel.
- **the shares in `MissionPace` (0.5/0.8/1.3/2)** - how much of your usual day or week a count asks for. All of the count types and the stale PBs move with them.
- **the shares in `ClanPace` (0.8 for most, 0.4 for clanmate snipes)** - how much of the clan's usual week a clan mission asks for.
- **daily weights** - the second daily names a map 40 to 48% of the time with these, a bit less if you're in a clan. It was over 80% before, and only like 1 in 10 active players actually goes and plays the map we name. The clanmate snipe is at 40, which should be around every 11 days. At 10 it was more like every 40 and it's a fun one.
- **`xp_multiplier` on the ones that name a map** - 1.60 on dailies, 1.45 on snipes and weeklies (the weekly snipe stays at 1.25, it was already there). That's around 50% more than a count mission gives. The daily map of the day stays at 0.80 because the map already gives XP by itself.
- **your streak**, in `MissionSkillService` - the one 30% down your top 30, never higher than your 5th best. We used to read a top 10, and that was always a streak you'd hit a handful of times ever. If your best is over 1.5x the median of your top 10 that's a fluke, and we use the median times 0.80/0.90/1.05/1.30.
- **`streakTarget` (0.5/0.7/0.9/1.0)** - how much of the reference `STREAK_ON_MAP` asks for. At 90+ skill hard asks for all of it and extreme for one more.
- **`ComplexityBand` (1 to 15, 3 wide)** - go wider and more of your scores count, but it's less precise.
- **`WR_DENSITY_THRESHOLD` (0.85), `CLIMB_GAP_SLOPE` (0.70)** - when the dampener kicks in, and how hard on a map you have a score on. `WR_DENSITY_SLOPE` (0.40) is for when you don't.
- **XP curves** - in `curves`, from `mission_templates.xp_curve_id`. V61 nerfed mid and high skill XP. Change the points, there's no constant for it.
- **items** - 20% for the active crate, and if not, 15% for a random poolable item. Both in `MissionBuilderService`.

### Things not to do

- If you find yourself writing `if band == X && type == Y`, there's a hole in the floors and ceilings. I think I've added enough decimals for a headache lol
- Don't strip the `LAST_FAIL_REASON` debug, its a good study within the debug logs when someone cries "I got no missions", that's probably our gateway to finding out why

### Smoke check when something feels off

For a player you know, get:

1. `skillLevel`, `topAp` and `rawApForOneGain` per category
2. `band`, `targetAp` / `targetAcc`, the map's complexity and its WR for each active mission
3. `targetAp / topAp`, which should be around:

| Band | Normal | Under 50 skill |
|---|---|---|
| easy | 0.85-0.96 | 0.83-0.93 |
| medium | 0.92-0.97 | 0.90-0.95 |
| hard | 0.95-0.98 | 0.93-0.96 |
| extreme | 0.97-1.005 | the same |

If extreme keeps coming out under 0.95, it's the dampener or the "too easy" check rejecting the good ones and leaving you with a soft one. Look at `LAST_FAIL_REASON` before changing any constant.

---

## 6. Shared missions

Community and clan missions are one row in `user_missions` with `user_id` null, and everybody's plays go into that same row. A community mission belongs to an event if its template has an `event_id`, there's no separate pool for it.

### The bit you must not break

The counter only moves with a native `progress_count = progress_count + :n`, as everyone writes to the same row. Never touch it through JPA. Two people submitting at once would lose one of the two and nothing would ever tell you.

Finishing it is a native update too. It only works if the row is still active and past its target. Whoever gets the 1 back publishes `SharedMissionCompletedEvent`, everyone else gets a 0 and does nothing. That's how rewards only go out once.

### Contributions

`mission_contributions` has one row per player per mission. `acceptContribution` adds to it, cuts it at the cap and gives back what it really took, and only that goes to the bar, which is always the sum of everyone. `MissionContributionQueryTest` checks it on a real Postgres, run it if you go near that SQL.

The cap is `maxPerUser`, null for none. Binary types are always capped at 1. A "get 95% on this map" with a count of 500 needs 500 different people.

### Who gets paid

XP and item both, one player per transaction. `rewarded_at` gets set before the reward in that same transaction, so a crash halfway continues where it was and never pays twice. The hourly sweep retries whoever is left and opens the community missions whose time has come.

- **Community** - everyone who contributed, in the order they joined. Level and milestone items are serialized and that order decides who gets which number.
- **Clan** - biggest contribution first. On a pooled one you need at least half of one member's share (`minRewardedContribution`), and less than that when the clan's target is smaller than the one on the template.

`rebuildXpTotals` and `findXpTimeline` read this XP from the contributions and leave the shared row out. If you change one of them, change the other.

### Community and events

- Community missions never hold back an event week or the event bonus. One goal nobody finished would leave everyone stuck there forever.
- The ones in an event only count for people who joined that event. They open and close on the template's own dates, whatever week you've unlocked.

### Map of the day

One map a day for everyone, from 4am to 4am. It's a community mission underneath, so the counter, the rewards and the XP rebuild are the ones above. `maps_of_the_day` has one row per day with its map and its mission, and that's how we know what was already shown.

- **XP** - 50 for everyone who passes it, plus 10 per player, up to 1000 (`fixed_xp`, `xpPerPlayer` and `maxXp` on the `map_of_the_day` template). It's worked out when the day closes, so playing early doesn't get you less. You count once a day.
- **The map** - the category that has waited the longest goes next, then a random ranked map from it that 10+ people played in the last 30 days. A map that was already up is a lot less likely to come back and it takes 180 days to be like new again.
- **Set by hand** - ranking can set any day from tomorrow on, that wins over the random one. If that map gets unranked before its day, it picks a random one.
- **`rollOver`** - closes yesterday and opens today. It runs right before the dailies roll, as `PLAY_SPECIFIC_MAP` needs the map, and again every 10 minutes in case the server was down at 4am.
- Its XP doesn't count for XP missions, clan ones included. It comes in right after the new dailies, so it'd fill today's XP goal with yesterday's map.
- It's not in the community missions list, it has its own endpoints.

### Clans

3 per clan per week, opened by `ClanMissionOpener`. There's two kinds:

- **pooled** - one counter for the whole clan. It asks for 80% of what the clan does in a usual week, whatever the mission counts.
- **per member** - everyone gets their own rolled mission, and the clan needs clears from 60% of the people who usually get a PB in a week.

"Usual" is the same idea as your own pace, the median of the last 4 weeks with something on them, over whoever is in the clan right now (`ClanPace`). It used to go by member count only, so a quiet clan finished "Clan scores" 1 in 4 weeks and a busy one 9 in 10. With this it's about 2 in 3 for both.

- clanmate snipes are 40% of the clan's PBs in that category, not a count of past snipes
- the map of the day one needs 30% of the people who usually play, never under 2 unless only one of you plays. This one's a guess, there's no history of who plays it yet
- under 2 active weeks it goes by headcount. The number on the template is for 5 members, and per member ones need one clear for every 5

A pooled one only counts the people who can add to it. Playtime looks at who had a recorded play in the last 14 days and doesn't open if that's nobody, and clanmate snipes need at least 2 members. The size is decided when it opens, so people joining midweek make it easier and that's okay.

Rewards and Standing for these are in `ClanMissionService`.

Okay thanks bye
