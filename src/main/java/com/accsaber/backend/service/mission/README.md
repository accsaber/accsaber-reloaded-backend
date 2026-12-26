# Missions

Daily and weekly objectives, tailored per player. Targets are built from each player's per-category skill, top AP, "AP for one gain" threshold, recent streaks, and the actual leaderboard on the picked map. Before touching any constant in here,

This only covers assignment and calibration. Mission completion lives in `MissionProgressService` and runs off score-submitted events. If you lower the target of a live event mission, `EventMissionSettleScheduler` completes and pays the rows that are already at or past it within 15 minutes, oldest `completed_at` first.

---

## 1. The flow

It starts in `MissionAssignmentService`, triggered one of three ways:

- daily cron (4am) and weekly cron (Monday 4am) - wipes non-completed missions for the pool, re-rolls everyone
- login - fills missing daily/weekly if the user has none
- manual regen (admin/debug) - wipes and re-rolls a single user

For each user it builds a `MissionAssignmentContext` (active categories, per-category skills, ranked plays, rolling daily XP), then:

- daily: picks 2 missions. First slot is from "guaranteed-doable" templates if any exist, the rest are weighted by `MissionTemplate.weight`. Tries to avoid repeating categories.
- weekly: one mission per active category, with one randomly-chosen slot forced to extreme.

Picking a mission goes through `MissionBuilderService.pickAndBuild[ForCategory]`:

1. weighted template pick
2. category pick (skips overall, respects already-used)
3. dispatch to the right `build*` method based on `MissionType`
4. that method pulls math from `MissionTargetService`, `MissionSkillService`, `MissionCalibrationService`
5. returns a `UserMission`, or `null` and stashes a reason in `LAST_FAIL_REASON` (only logged at debug)

`MissionPoolCache` is loaded once per rollout (templates + poolable items + per-map WR cache) and shared. Don't query it from inside build methods.

---

## 2. What influences what

Common stuff every build pulls from the context:

- `skillByCategoryId` - per-category `UserCategorySkill` (skillLevel, topAp, rawApForOneGain)
- `rankedPlaysByCategoryId` - used by the cross-category skill lift to cool things down when the target category is under-played
- `rollingDailyXp` - only `XP_IN_WINDOW` cares

### Per mission type

- **PLAY_N_MAPS** - just a count, no map picked. Count picked by band. I have this disabled currently since not everyone will have the plugin at the start, but just gotta turn bool to true in DB. Counts partials by default - set `requirePass` if you don't want that (see the credit gate below).
- **XP_IN_WINDOW** - `rollingDailyXp * bandMultiplier`, floored at 100.
- **ACC_ON_MAP / AP_ON_MAP** - full map-target pipeline (below). The acc variant converts to acc + score at the end; the AP variant uses the rawAp directly.
- **PB_SPECIFIC_MAP** - same pipeline, plus a `pbFreshnessBoost` XP bonus if the existing PB is recent. With no score on the picked map the band clamps to easy for the whole target computation (anchor, floors, caps, `minMeaningfulTarget`, XP and the stored band), since completion for this type is just "an active score on the target map". The map is still sampled and WR-floor checked against the rolled band, so a strong map stays a strong map and only the ask drops.
- **PB_ABOVE_THRESHOLD** - percentile of the user's own scores (70/45/22/10 for easy/medium/hard/extreme) times a small shift (0.98/1.0/1.015/1.02), capped at 0.97 * topAp (with the skill-aware nerf described below for easy/medium/hard). Needs at least 2 qualifying scores or it fails. The percentile runs over your top 100 scores at most (`PB_ANCHOR_POOL_CAP`), so roughly 70 maps qualify however deep your score list goes.
- **SNIPE_PLAYER_ON_MAP** - two branches in `computeSnipeTarget` (has-score vs no-score). Candidate filter uses `snipeMaxSkillDistance` (5/8/12/18) to avoid asking you to snipe someone two tiers above.
- **STREAK_ON_MAP** - streak target built from the user's *per-complexity-band* representative streak, not one blended category number. The map is sampled first, its complexity resolves to a 3-wide half-open band (`[1,4) [4,7) [7,10) [10,13) [13,16)`), and we pull the user's top streaks **on maps in that band only** (`representativeUserStreakForComplexityBand`). That `bandAbility` feeds both the reference and the `bandAbility + 1` cap, so a hard map is measured against how the user streaks on hard maps - not inflated by their easy-map streaks. Reference = `0.6*avg + 0.4*max` of the map's own top-5 streaks; a ranked map always has imported scores, so `bandAbility` is only a defensive fallback if that leaderboard ever comes back empty. Final demand = `streakTargetFor(band)` clamped to `[3, bandAbility + 1]`. The `< 3` gate now runs **after** the pick on `bandAbility`, inside a `COMPUTE_MAP_RETRIES` resample loop: if the sampled map lands in a band the user can't streak 3 on, we resample rather than drop the mission. If the user has no streak data in the band at all, `bandAbility` falls back to their category-wide representative streak translated down by `complexityTranslationFactor` (so an easy-map streak isn't reused as-is on a hard map).
- **STREAK_N_IN_CATEGORY** - same streak logic, plus a count. Routes through the shared `streakTargetFor(band)` so band shaping matches STREAK_ON_MAP; extreme + top-tier (skill >= 90) still gets `+1` on the streak.
- **STREAK_SUM_N** - **event-only** (see the event-only block below). Every submitted score adds its `streak115` to `progressCount` until it reaches `targetCount` - no per-map dedupe, and partials count, so attempts are included by design. It's the only type that sums a score field other than XP. Be aware the additive count is grindable on one easy map, which is fine for a fixed-target event mission but would need a per-map cap for a calibrated pool.
- **SNIPE_RIVAL_ANY_MAP** - **event-only**. Nothing like `SNIPE_PLAYER_ON_MAP`: no frozen target, no map pick. On each active score it asks `existsRivalScoreBelow(mapDifficulty, rivalIds, score)` and counts up to `targetCount`. Rival ids come from `user_relations` (type `rival`, outgoing only) and are resolved **once per score** via `EvalContext`, not once per mission - `evaluateAllForUser` loops every active mission and rival lists are uncapped. No skill gate and no per-map dedupe, so it's trivially satisfiable against a weak rival, and it counts "scored above a rival" rather than strictly "was below, now above"; fine for a fixed-XP `targetCount = 1` event mission, not for a calibrated one.
- **AP_GAIN_OVERALL** - **event-only**. Accumulates into `progressAp` (NUMERIC) against `targetAp`; `progressCount` is an INTEGER and can't hold fractional AP. The gain per score is `active_overall_row.ap - supersedes.ap` via `findActiveApGainOverPrevious`. **The `score.isActive()` guard is load-bearing**: a worse score still fires `ScoreSubmittedEvent` but triggers no stats recalc, so without the guard we'd re-read the same unchanged row and credit the *previous* score's gain again, forever. Reweights are immune by construction - `ScoreRecalculationService` mints new AP versions without firing the event - which is why this is incremental rather than a snapshot diff against `assignedAt`.
- **BATCH_PLAY_N** - **event-only**. Resolves the latest `released` batch at *evaluation* time (not assignment), memoized per score in `EvalContext`, then checks the played difficulty belongs to it. Deliberate: over a 4-week event "the latest batch" should follow the newest release. Progress already banked on a previous batch stays banked. Counts partials, like `PLAY_N_MAPS` - it's a "play" mission, not a "score" one. Set `requirePb` on the template to make it count only active scores (personal bests) instead.
- **PB_RANKED_BEFORE_N** - **event-only**. Counts active scores on difficulties whose `rankedAt` is before `targetRankedBefore`. An optional `event_targets.rankedAfter` adds a lower bound ("ranked in 2026"), read off the template at evaluation, so it has no `user_missions` column and the plugin's playlist for it still only knows the before date. That's the AccSaber *ranking* date, not the BeatSaver upload date - we don't store the latter (the field isn't even on `BeatSaverMapResponse`, and `@JsonIgnoreProperties` drops it), so "old song" missions are not expressible today. `rankedAt` is also `now()`-defaulted at import, so it's noisy for legacy rows.
- **CAMPAIGN_COMPLETE_N** - **event-only, and the only non-score-triggered type.** Driven by `CampaignCompletedEvent`, published from inside `CampaignEvaluationService.evaluateCampaignCompletion`'s `newlyCompleted` guard - that one site covers all five paths that can complete a campaign (score submit, curated transition, legacy import, bulk settle), and the guard stops it double-firing on the uncurated→curated re-entry. `targetCuratedOnly` filters on `campaign.status == CURATED`; leave it null for "any campaign". Note campaign completion is **reversible** (`recomputeAfterRequirementChange` demotes to IN_PROGRESS), so the same user can legitimately re-complete and re-fire.
- **MISSIONS_COMPLETE_N** - fixed target, trigger `MISSION`. Counts the player's own **daily and weekly** clears, one each, credited from `completeMission` through `creditMissionCompletion`. Clears of any other pool (event, clan member rows, community) never count, which is also what stops it feeding itself. Seeded as the pooled clan template `clan_missions_pooled` (V186).

### Event-only types

`STREAK_SUM_N`, `SNIPE_RIVAL_ANY_MAP`, `AP_GAIN_OVERALL`, `BATCH_PLAY_N`, `PB_RANKED_BEFORE_N`, `CAMPAIGN_COMPLETE_N` and `MISSIONS_COMPLETE_N` have **no build path** - `buildMission` returns `failBuild("event-only-type")` and `chk_mission_templates_event_only_types` pins them to `pool = 'event'`. Their targets are fixed in `event_targets`, so they skip the whole band/skill/map-pick/XP-curve pipeline. That's what makes them cheap: `AP_GAIN_OVERALL` in particular has no calibration anchor available (`rawApForOneGain` is NULL for overall by construction), which would be a blocker for a daily/weekly variant but is irrelevant to a fixed event target. To promote one, drop it from that constraint and give it a real `build*` method.

### The credit gate (`requirePass`)

`event_targets.requirePass` is an optional boolean on the template, checked in `MissionProgressService.isCreditable` before a score is dispatched to any `evaluate` branch. When it's true the score only earns credit if it is **not partial** and **carries no No Fail**. Absent or false, nothing changes, which is why every pre-existing test passes untouched.

It exists because the repeatable `alphas_end_w4_play_20` (Marathon, 20 plays for 200 XP + a tradeable Alpha Crate, uncapped) was farmable without ever finishing a map: `evalPlayN` credits any `ScoreSubmittedEvent`, and partials fire one. Quit at five seconds, twenty times, collect a crate. NF is the other half of the same hole, since with it on you can fail the map and still hand in a full completion.

Two things to know if you reuse it:

- It sits in `evaluateAllForUser`, **not** inside `evaluate`, so the `IllegalStateException` guarding non-score types stays reachable. Keep it there.
- The check is per-mission (it reads that mission's own template), so setting it on one event template doesn't touch daily/weekly. `creditXpToWindowMissions` bypasses it on purpose - mission-reward XP isn't a play.
- Deploy order matters: the field has to exist in `EventMissionTargets` **before** any row carries it, or Jackson fails the unknown property and reading the template row blows up.

It deliberately does not cover the other two things that make Marathon cheap: no accuracy floor, and no distinct-map dedupe (the same 90-second map twenty times still counts). Those were considered and left out.

### Triggers

`MissionType` carries a `MissionTrigger` (`SCORE`, `CAMPAIGN` or `MISSION`). `MissionProgressService.openMissionsFor(userId, trigger)` filters by it before dispatch, so each listener only ever sees missions it can evaluate. The score switch throws `IllegalStateException` on a non-SCORE type rather than returning false - it's unreachable by construction, and a throw fails loudly if the filter ever regresses instead of silently never completing. Adding a new type is still a compile error in both switches, and in `MissionType`'s own constructor, which is where the progress axis below gets declared.
- **COMEBACK_PB** - random active score older than a year. No target AP, because completion is `evalPbSpecificMap`, which only wants a new PB on that map, so the build skips the map pool, the curve math and every cap. The band comes off `rawApForOneGain` (under 600 easy, under 950 medium, above that hard) and only decides XP. Its template description has no `{ap}` placeholder, so nothing renders a missing number.
- **SCORES_N** - always re-bands to easy or medium, XP scaled by `0.5 + 0.5 * count`.

### Progress display

Every accumulating type banks into a *different* pair of columns - `progressCount`/`targetCount` for the count types, `progressCount`/`targetXp` for `XP_IN_WINDOW`, `progressAp`/`targetAp` for `AP_GAIN_OVERALL` - so a client that binds a bar to `progressCount / targetCount` silently renders nothing for the other two. `MissionResponse.progressValue` / `targetValue` are the normalised pair to bind to: same numbers, one field. Which pair a type uses is declared once on the type itself as a `MissionProgressAxis` (`COUNT`, `XP`, `AP`, `BINARY`), so there is no per-type switch to keep in sync any more. The raw columns stay on the DTO, so nothing that already reads them breaks.

That axis is also what lets one banking path serve both personal and community missions. `evaluate` returns **how much** a score contributed rather than a boolean, and the caller decides where to put it: `bankPersonal` writes it onto the entity, `contribute` sends it to the shared community row.

Binary types (`ACC_ON_MAP`, `AP_ON_MAP`, `PB_SPECIFIC_MAP`, `COMEBACK_PB`, `SNIPE_PLAYER_ON_MAP`, `STREAK_ON_MAP`) complete off a single score and accumulate nothing, so both fields are null - that's the signal to draw no bar, not a bug. On a template response (`fromTemplate`, i.e. a locked or not-yet-started mission) only `targetValue` is populated; treat the missing `progressValue` as 0.

**`AP_GAIN_OVERALL` additionally mirrors into `progressCount`/`targetCount`** (`countProgress` / `countTarget`), which is why a type that never touches `progressCount` still reports one. The plugin is frozen: `AccSaberMission` has no `progressAp` field, and `AccSaberMissionScreen.ShowProgress` gates the bar on `TargetCount != null || TargetXp != null`, so without the mirror the plugin draws nothing at all for this type. Progress floors and the target ceils, so the mirrored pair can never read `5 / 5` while `progressAp` is still short of `targetAp` - the bar rounds down, never up. The mirror only fires when `targetCount` is null, so it can't shadow a real count. Drop it if the plugin ever learns to read `progressValue`.

### Bands

- Daily: random via `pickBand` - 30/40/25/5 (easy/medium/hard/extreme).
- Weekly: one slot forced to extreme, rest random.
- Map-picking missions can override the forced band if you already have a score on the picked map. The band gets blended with one derived from `weightedAp / maxWeightedAp` (60% assigned, 40% derived) via `blendBands`. This stops "you 99%'d this map, here's an extreme for +2 AP."
- `PB_SPECIFIC_MAP` goes the other way when you have *no* score on the picked map: the band drops to easy, because that mission completes on any active score and there is nothing to improve on yet.

### The shared map-target pipeline

Everything from `skillAnchored` down lives in `cappedTargetForPick`, which ACC_ON_MAP, AP_ON_MAP and PB_SPECIFIC_MAP all call with their own pick and effective band. Snipe does its own slightly different shape:

| Step | What it does | Notes |
|---|---|---|
| `threshold = liftedThreshold(rawApForOneGain)` | starts from the user's "AP for one gain" | cross-category lift kicks in when the skill disparity is >= 10 |
| `skillAnchored = skillAnchor(threshold, band, skill, skillLevel)` | what calibration "wants" before looking at the map | a step into the room between the threshold and `topApCeiling(band)`, fractions 0.10 / 0.30 / 0.55 / 0.85, clamped to the ceiling |
| `mapTarget = mapAwareTarget(...)` | walks the leaderboard for a comparable AP | uses user's skill and existing AP if any |
| `target = blendSkillAndMapTarget` | 30% skill / 70% map | map weight dominates so weak maps don't get inflated targets |
| `target = max(target, skillAnchored * skillFloorFraction(band))` | floor: don't go below skill anchor by too much | fractions 0.935 / 0.95 / 0.965 / 0.975 |
| `target = max(target, bandLiftedFloorAp(existing, complexity, band))` | only if user has a score | ensures PB missions actually beat the existing PB |
| `target = capExtremeAtTopAp(target, band, skill, skillLevel)` | hard ceiling vs topAp | factors 0.96 / 0.97 / 0.98 / 1.005; for skill < 70 the easy/medium/hard factors get a smoothstep nerf (up to ~7% at skill 0) so a 46-skill player doesn't get told to score 98% of their topAp on a hard map. Extreme is exempt - it should stay the only band that stretches past topAp |
| `target = capAtMapRealisticCeiling(...)` | skill-aware fraction of map WR | prevents "beat the WR" assignments |
| `target = applyLeaderboardDensityDampener(...)` | drop if the top of the leaderboard is too dense | only fires on hard/extreme |
| `target = applyComplexityAwareScoreTargetCap(...)` | ceiling from how you actually accuracy at this complexity | compares in normalized space (`ap / (complexity - shift)`) and multiplies back out by the picked map's own complexity, so it does not care where in the band the map sits; band multipliers 1.03 / 1.06 / 1.10 / 1.15. Sample is your top scores in the map's 3-wide complexity band, 5 minimum, otherwise a category-wide normalized sample. Sampled once per band per user, memoized on `MissionAssignmentContext` alongside `complexityBandAbility` |
| reject if `target <= existing` OR `target < minMeaningfulTarget` | sanity check | `minMeaningfulTarget` uses `0.70 * topAp` for hard/extreme - anything below that is busywork |

### Snipe specifically

Has-score branch: target = `max(bandLiftedFloorAp(userCurrentAp), skillFloor)`, capped + dampened.

No-score branch: blend skill-anchored (`threshold * snipeBandFraction`) with map target, cap. A small slack multiplier (1.0/1.01/1.03/1.04) is allowed on the candidate AP cap so we have a few candidates to pick from - but that inflated cap is then re-clamped by `capExtremeAtTopAp`, so for low-skill players where target already hits the ceiling, slack effectively turns off instead of letting a snipee 5% above their topAp sneak through.

Both branches feed `pickSnipeCandidate`, which ranks viable candidates by closeness to the target AP and picks one of the top 3.

The candidate query (`findSnipeCandidatesAboveBaselineWithSkill`) is **relevance-ordered by `ABS(s.ap - :targetAp)`** and then truncated to `SNIPE_CANDIDATE_LIMIT * 2`. That ordering is load-bearing, not cosmetic: the `LIMIT` decides which slice of the leaderboard Java ever sees, so the DB must rank by relevance to the target *before* the cut. Ordering it by anything else (`s.ap ASC` in particular) turns the limit into "hand me the weakest scores on the map" - the Java-side sort can only re-rank what survived the cut, so a strong player gets offered a snipe hundreds of AP below their level. This bit us once already; every map with more than `LIMIT * 2` eligible candidates is affected, which is most of them.

The two branches get **different** `minAp` floors, on purpose:

- **No-score branch**: `minAp = target * snipeFloorFraction(band)`. This is where snipes were wobbly - the target comes off the skill anchor blended with the map, and without a floor `pickSnipeCandidate` happily returns "closest to target" even when the closest thing on the map is 150 AP short. `slack` bounds how far above the target a candidate may sit; `snipeFloorFraction` bounds how far below.
- **Has-score branch**: `minAp = userCurrentAp`, and `apCap` stays exactly `target`. Do **not** apply `snipeFloorFraction` here. This branch was never the problem: it targets `bandLiftedFloorAp(userCurrentAp)`, so it already demands a real climb off your own PB rather than off the anchor (measured: 0.976 avg targetAp/topAp vs 0.872 on the no-score branch). The `userCurrentAp` floor is only a guard against a candidate whose raw `score` beats yours while its **AP is lower** - possible because `baseline` filters on modifier-multiplied `score` but snipes rank on AP.

The reason the has-score branch can't take a >1.0 floor: its `apCap` *is* the target, so a floor above 1.0 empties the window and every such snipe fails forever. That's a real trap - if you ever want a floor there, give it `snipeSlack` first.

`snipeDistance` (the XP boost input, `1 + min(distance/500, 0.5)`) is also computed per branch, for the same reason - it means "how far you're being asked to climb", and on a map you've never played there is no "from":

- **Has-score**: `target.ap - ageAdjustedUserAp(yourScore)` - a real climb off your own PB.
- **No-score**: `bandEquivalentClimb` = `bandLiftedFloorAp(target, ...) - target`, i.e. the lift *this band would have asked for* if the target were your PB. Same quantity the has-score branch produces, same machinery, so the two branches pay comparable XP for comparable work.

Do **not** go back to `effectiveUserAp = ZERO` on the no-score branch. That makes `snipeDistance` the target's *entire* AP (600-900), which blows past the boost's saturation point (250) every single time, so **every** no-score snipe silently pays the maximum 1.5x - a no-score easy paid 1.5x while a has-score extreme paid 1.148x. Easiest missions, biggest multiplier.

---

## 3. Helper map + how to balance

### Where stuff lives

- `MissionAssignmentService` - cron, rollout, daily/weekly assignment, context build
- `MissionBuilderService` - per-type `build*` dispatch, snipe candidate selection, count/band rolls, item rolls
- `MissionTargetService` - all map/leaderboard-relative math (sample map, mapAwareTarget, caps, dampeners, band fractions)
- `MissionSkillService` - skill-relative math (cross-category lift, streak smoothing, age-adjusted AP, PB freshness)
- `MissionCalibrationService` - curve math (rawAp <-> acc, complexity range, lifted floor, XP reward)
- `MissionProgressService` - score-event evaluation, mission completion
- `MissionRolloverService` - deterministic seed + next-rollover instant
- `MissionTemplateService`, `MissionQueryService` - template CRUD + read APIs
- `MissionPoolCache`, `MissionAssignmentContext`, `MapPick` - pass-through records

### Knobs you'll actually want to tune (🤤)

- **`EXTREME_BOOST` (1.35)** in `MissionCalibrationService` - how much harder extreme is than hard. Past 1.5 and extreme becomes "impossible" rather than "hard."
- **per-template band multipliers** - live in the `mission_templates` DB rows, not hardcoded. Edit per-template in SQL. They price XP, so raising one makes a band pay more, not ask more.
- **`anchorFraction` (0.10 / 0.30 / 0.55 / 0.85)** in `MissionTargetService` - how far into your remaining headroom the anchor steps. This is the band's only say in the pre-map number, so it is the first thing to reach for if a band feels soft or brutal across the board. At 0.9 or above the anchor sits on the ceiling itself and the map blend has nothing left to do.
- **`bandLiftedFloorAp` step + headroomFraction** - "improve PB by ~X% normalized" floor. Easy at 0.015 / 0.15 is already a real step; pushing it past 0.05 makes easy feel like hard.
- **`skillFloorFraction` (0.935/0.95/0.965/0.975)** - floor for map-blended target vs skill-anchored. Lower = more lazy maps slip through, higher = pipeline rejects too many candidates.
- **`snipeBandFraction` (0.93/0.95/0.97/0.985)** - mirrors `skillFloorFraction` by design. Keep them aligned.
- **`capExtremeAtTopAp` factors (0.96/0.97/0.98/1.005)** - extreme is intentionally allowed slightly above topAp (1.005). Drop below 1.0 and extreme = "match your current best", which is what we have hard for. There's also a smoothstep skill-aware nerf on easy/medium/hard (`applySkillAwareTopApNerf`, max 7% at skill 0, smoothly tapering to 0 at skill 70) so lower-half players don't get hard missions asking for ~98% of their topAp. The smoothstep means there's no cliff at 70 - drift is tiny up to skill 60 and only really bites under 50. Extreme is exempt by design; if you want lower-skill extreme tuned, tune `EXTREME_BOOST` or the per-template multiplier instead.
- **`mapWrFloorForBand` (0.80/0.86/0.90/0.94)** - rejects maps where the WR is too far below the user's topAp. Lower = more easy maps assigned to strong players.
- **`snipeFloorFraction(band)` (0.95/0.97/0.99/1.01)** - how far below the computed target a snipe candidate may sit before it's rejected (this is what the old notes called `minClimbFractionFor`, which was documented here for months but never actually existed in code). These are deliberately high because the target is anchored off `rawApForOneGain` - it's already a "one real gain" reference, not a stretch goal, so a snipe meaningfully below it isn't worth assigning. Extreme is **above 1.0** by design: it must beat the target, not match it. If you lower these, the "+2 AP snipe classified as extreme" bug comes back, and so does "snipe an 850 when you gain at 1040".
- **`snipeSlack(band)` (1.00/1.01/1.03/1.04)** - upper bound of the no-score window. Must stay strictly above `snipeFloorFraction` for the same band or that band becomes unassignable: the window is `[target * floorFraction, target * slack]`, and if the floor crosses the slack there is no AP a candidate could have.

  These knobs decide *quality*; the width they leave decides *how often a snipe gets assigned at all*. Measured on dev with 0.95/0.97/0.99/1.01, per-map viability is 8.5/11.8/13.1/13.2% and an 8-attempt build succeeds ~51/64/68/68% (vs ~53/65/70/71% at 0.93/0.95/0.96/0.97 - the floor is cheap; the **slack** cap is what drives the failure rate). A failed snipe falls through to another template rather than costing a slot, so failures cost snipe *frequency*, not missions. If snipes feel too rare, widen `snipeSlack` or raise `MAP_SAMPLE_ATTEMPTS`; don't drop the floor, that just reopens the "snipe an 850 when you gain at 1040" bug.
- **`pickBand` distribution (30/40/25/5)** - daily band mix. Bumping extreme past 10% gets visibly frustrating in the feedback channel.
- **`pickCount` `centerFrac` (0.17/0.50/0.83/1.00)** - where in `[min, max]` count missions center per band.
- **`representativeUserStreak` outlier rule** - if `max > median * 1.5`, switch to `median * bandMultiplier`. Without this, one fluke 115-streak permanently inflates streak missions. `max`/`median` are read from the top `STREAK_OUTLIER_WINDOW` (10) values only, so widening the sample below does not shift this rule.

- **`representativeUserStreak` sample depth** - the query pulls the top `STREAK_SAMPLE_SIZE` (30) streaks, and the non-outlier reference is one band-agnostic pick at `STREAK_REFERENCE_DEPTH` (0.30) of the list, floored at index `STREAK_MIN_DEPTH_INDEX` (4). A top-10 window could only ever return a streak the player hit a handful of times ever - for a player whose 10 best streaks all sit within a 2-note span, every index returned the same number, which is what made these missions feel unmovable. The floor keeps players with fewer than 10 recorded streaks on exactly the pre-existing `hard` reference; band shaping lives solely in `streakTargetFor`.
- **`streakTargetFor` (0.5/0.7/0.9/1.0)** - streak target vs map reference. Hard/extreme get a `+1` for top-tier players.
- **streak complexity bands (`STREAK_COMPLEXITY_MIN/MAX/BAND_SIZE` = 1/15/3)** - width of the complexity buckets the per-band representative streak is drawn from. Wider bands = more of the user's scores qualify but coarser difficulty matching. Bands are half-open so fractional complexities never fall in a gap; keep it that way if you retune.
- **`STREAK_COMPLEXITY_BASE_FACTOR` (0.95) / `STREAK_COMPLEXITY_FACTOR_STEP` (0.15)** - the `complexityTranslationFactor` ramp (`0.95 → 0.35` across the 5 bands) that scales a category-wide streak down when the user has *no* streaks in the picked map's band. Only fires on that empty-band fallback - never double-applied to a band-matched streak.
- **`WR_DENSITY_THRESHOLD` (0.85), `CLIMB_GAP_SLOPE` (0.70)** - density dampener. Only fires on hard/extreme.
- **XP curves** - live in `curves` (POINT_LOOKUP) referenced by `mission_templates.xp_curve_id`. V61 nerfed mid/high-skill XP; re-tune the curve points, not constants.

### Things not to do

- If you find yourself writing `if band == X && type == Y`, there's a hole in the floor/ceiling pipeline. I think I've added enough decimals for a headache lol
- Don't strip the `LAST_FAIL_REASON` debug, its a good study within the debug logs when someone cries "I got no missions", that's probably our gateway to finding out why

### Smoke check when something feels off

For a known player, dump:

1. `skillLevel`, `topAp`, `rawApForOneGain` per category
2. For each active mission: `band`, `targetAp` / `targetAcc`, `mapDifficulty.complexity`, map WR
3. Check `targetAp / topAp` lands roughly in:
   - easy: 0.85-0.96 (skill <70 shaves a couple points off the top - sub-50 players closer to 0.83-0.93)
   - medium: 0.92-0.97 (same nerf - sub-50 sits closer to 0.90-0.95)
   - hard: 0.95-0.98 (same nerf - sub-50 sits closer to 0.93-0.96)
   - extreme: 0.97-1.005 (exempt from the skill nerf, same at any skill)

If extreme is consistently coming out below 0.95, the density dampener or `minMeaningfulTarget` is rejecting the strong candidates and falling back to a soft one - check the `LAST_FAIL_REASON` distribution before tweaking any constant

---

## 4. Community missions

A community mission is one the whole playerbase chips away at together. There is exactly one row for it, in `user_missions`, with `user_id` null, and everybody's plays land on that same row. `pool = 'community'`; whether it belongs to an event is just `mission_templates.event_id`, same as it has always been, so there is no second enum value for "community event mission".

Targets are fixed in `event_targets` like event missions, so none of the band/skill/map-pick pipeline above runs. `MissionBuilderService` never sees these.

### The bit you must not break

Every player submitting a score hits the same row, so the shared counter is bumped by a native atomic `progress_count = progress_count + :n`. **Never touch it through JPA.** Two concurrent submissions doing read-modify-write on a managed entity silently lose one of the increments, and nothing would ever tell you. `contribute()` deliberately calls no setter on the shared mission.

Completion is claimed by a conditional native UPDATE that only fires when the row is still active and already past its target. Whichever transaction gets the 1 back owns the payout and publishes `SharedMissionCompletedEvent`. Everyone else gets 0 and does nothing, so the reward fan-out happens once even under a pile-up.

### Contributions are the authority, the bar is not

`mission_contributions` holds one row per player per mission. `acceptContribution` is a single statement that snapshots the prior value in a CTE, upserts with `LEAST(..., COALESCE(cap, ...))`, and returns **the accepted delta**. That delta is what gets banked, which is what keeps the bar equal to the sum of contributions even when a cap clips someone. `MissionContributionQueryTest` pins this against a real Postgres, so run it if you go near that SQL.

Per-player cap is `event_targets.maxPerUser`, null meaning uncapped. BINARY types are hard-capped at 1 in code whatever the template says, which is what turns "get 95% on this map" into "500 different players get 95% on this map" instead of one person replaying it.

### Who gets paid

Every contributor, XP and item both. `SharedMissionService.payRewards` walks them in `first_at` order because level and milestone reward items are serialized and serials go out in grant order. It pages, gives each player their own transaction, and stamps `rewarded_at` before awarding, so a crash mid-payout resumes instead of double-paying. The hourly sweep retries anyone still unpaid and opens missions whose window has come round.

### Two things that are deliberate

- **Community missions never gate event week progression or the event bonus.** `recomputeProgression` and `ensureAssignments` skip them. If they counted, one community goal the playerbase never finished would strand everyone below the next week forever.
- **Event-scoped ones only take plays from people who joined the event**, checked per score against the player's `UserEventProfile` set (memoised on `EvalContext`). Week scoping is the template's own `unlocks_at` / `completable_until`, so it is wall-clock, not the player's `unlockedWeek`.

The XP rebuild reads community reward XP from the contributions table, not the shared row, and the plain `user_missions` branch filters `user_id IS NOT NULL` so the shared row never gets summed into anybody's total. `rebuildXpTotals` and `findXpTimeline` both had to learn this, keep them in step.

Okay thanks bye
