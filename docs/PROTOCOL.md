# The SuperX / OriginIsland protocol

This is a distilled reference for vivo OriginOS's "atomic notification" (原子通知) system, known
internally as **SuperX**. It's the mechanism behind the OriginIsland pill.
Everything here was tested on vivo X200 Pro mini, OriginOS, Android 14/API 36, unless a section
says otherwise. §7 (custom cards) is from OriginOS 7's December 2026 update (`PD2419_A_17.2.15.3`,
SystemUIPlugin 17.0.9.51).

The full, verbatim bundle-key dictionary lives in
[`OriginIslandConstants.kt`](../app/src/main/java/com/originisle/android/island/OriginIslandConstants.kt);
this document explains how the pieces fit together and what actually works in practice.

## 1. Getting whitelisted: `setSuperXInfosSceneList`

SuperX cards are only rendered for apps OriginOS has explicitly granted. There is a hidden method on
`NotificationManager`:

```java
void setSuperXInfosSceneList(List<String> scenes, List<String> enabled, List<String> pkgs, List<String> allowed)
```

called reflectively (it's not in the public SDK). It's whitelisted **by package name** on vivo's
side — arbitrary third-party apps aren't normally granted it. This project's `applicationId` spoofs
a package (`com.autonavi.minimap`, AMap) that vivo's OS grants by default, purely to get onto that
allow-list; see the main README for the implications of that.

Scenes are named strings: `NAVIGATION`, `MOVIE`, `HEALTH_REGISTER`, `TAXI`, `TAKEOUT`, `DELIEVERY`
(sic), `CAR_STATE`, `METTING` (sic), `TRAIN`, `FLIGHT`, `INCALLING`, `VOIPCALL`, `TIMER`,
`RIDE_GUIDE`, `CRITICAL`. **In practice, only `NAVIGATION` was reliably granted** on the test device
even after requesting all of them — cards posted under any other scene were silently dropped. Use
`NAVIGATION` as the carrier scene and let the card *template* (see below) drive what it actually
looks like.

## 2. Posting a card

A SuperX card is just an ordinary `Notification`, posted with:

- tag = `"VIVO_SUPERX_TAG"` (this is what tells OriginOS to treat it specially),
- `setExtras(bundle)` where `bundle` is built as described below,
- through the normal `NotificationManager.notify(tag, id, notification)`.

Ending a card = posting a small bundle with `operation = 2`, `showNotify = false`, the same `scene`,
and `changedRecord = Int.MAX_VALUE`, under the same tag/id.

## 3. Bundle structure

Top-level keys (`notification.superx.*`) plus four sub-bundles:

| Sub-bundle | Key | Purpose |
|---|---|---|
| `baseInfos` | `notification.superx.baseInfos` | icon, title, content, sub-info (text/capsule/progress/loading), status overlay (success tick / generating spinner) |
| `infos` | `notification.superx.infos` | the **expanded card body** — shape depends on `template` |
| `shortInfos` | `notification.superx.shortInfos` | collapsed-state image/text (rarely the visible pill; superseded by `island`) |
| `island` (`island.superx.*`) | `notification.superx.island` | the actual **pill**: `leftInfo`/`rightInfo`, force-show, click behaviour |
| `capsule` | `notification.superx.capsule` | the tiny status chip (icon + short text, colours) |

### Card body templates (`notification.superx.template`)

| # | Name | Shape |
|---|---|---|
| 1 | Priority info | describe + coreInfo + one image |
| 2 | Progress visual | a progress bar with optional node markers |
| 3 | Text symmetry | `leftMain/leftSub · midIcon+midMsg · rightMain/rightSub` — the scoreboard layout, used for live scores. Also: `midMainType` 1 = icon / 2 = text (`midMainMsg`), `midTopMsg` (a line above the middle), `rightMainExtra` (drawn as a small red dot after the right name). Every text slot is a `SuperXChronometer`: a JSON `TimerFormat` (`base`, `countDown`, `started`, `elapsedFormatS/MS/HMS`…) ticks by itself, but past an hour it switches to the H:M:S format, so it can't show a football minute like `67'` |
| 4 | Base | title + content + sub-text/capsule/progress/loading — the general-purpose card |
| 5 | Navigation | one icon + a nav message string |
| 6 | Custom | a vivo "quick app" card container (not used by this app) |
| 7 | Custom RemoteViews | your own layout. Drawn on the island since SystemUIPlugin 17.0.9.51, see §7 |
| 8 | Buttons | up to 3 filled buttons (icon + label + click) |
| 9 | Driving navigation | highlighted/normal text pair + sub text |
| 1000 | Flashlight panel | vivo's own flashlight card, see §7 |

### Right-island templates (`island.superx.rightTemplate`)

| # | Shape |
|---|---|
| 1 | Wave (audio visualiser — media playback) |
| 2 | Progress ring |
| 3 | Loading spinner |
| 4 | Text + icon |
| 5 | Icon + text |
| 6 | Capsule text (a small pill of text, optionally coloured) |
| 7 | Two stacked lines (`rightInfo.doublelineText`, exactly two) |

The **left** island template is "icon + content" (1), or "icon + two stacked lines" (3) when
`leftInfo.doublelineText` holds exactly two lines. Live tennis uses 3 on the left and 7 on the
right: both names stacked, their set scores stacked opposite.

### The navigation templates (5 and 9)

Templates 5 and 9 exist for turn-by-turn navigation. `NavigationCard` posts template 9 unconditionally
for any recognised navigation notification (Maps, anything with `CATEGORY_NAVIGATION`) — no toggle,
it's the default path. Template 5 isn't posted by any card yet; only the in-app sample exists.

Citymapper's trip is navigation too (`TRIP_CHANNELS`: its `trip-progress` channel, no category). Its
notification has no title or text at all, only its own layout (`DecoratedCustomViewStyle`), so
`CustomViewText` inflates that `RemoteViews` in the app, as the shade does, and reads its text views:
`notification_title` "Ride 4 stops to", `notification_subtitle` "Bretagne", `notification_prediction`
"(4 stops away)". The pill shows the stop and "4 stops"; with no maneuver arrow, the app's icon.

Waze's driving card can't be supported: its sole notification is a foreground-service notice ("Waze /
Running. Tap to open.") with no subtext, no large icon and all three RemoteViews slots null, identical
whether it is navigating or just open. There is no turn data to read, so Waze is left out of `NAV_APPS`
rather than fed to `NavigationCard` as an empty driving card — it still casts as an ordinary generic
card, same as any other app's plain foreground-service notice. Turn it off in the Apps tab if you don't
want that.

| Key | Template | Carries |
|---|---|---|
| `infos.navIcon` / `infos.navMsg` | 5 | one icon and a single message line |
| `infos.dirIcon` | 9 | the maneuver arrow |
| `infos.mainHighlightText` / `infos.mainNormalText` | 9 | maneuver line (emphasised) + street line |
| `infos.dirSubText` | 9 | journey summary ("12 min · 4,5 km · 14:32") |
| `infos.dirAssistText` + `infos.dirAssistType` (1 = text) | 9 | secondary hint under the maneuver ("Keep left") |

`infos.laneList` (lane guidance) is catalogued in `OriginIslandConstants` but deliberately **not**
written by the builder: the protocol dump gives the key but not its element type, and handing vivo a
wrongly-typed list throws inside the system's own unparcel — on a live navigation card.

Template 9 is confirmed rendering correctly on hardware (X100U). Template 5 is not yet confirmed — a
rejected post looks identical to "the app did nothing" (see §4), so the in-app tester carries a sample
for it: if the sample never appears, the template is being dropped.

## 4. What makes vivo actually accept the post

This is the part that isn't documented anywhere and took the most trial and error. A SuperX
`notify()` missing ANY of the following is **silently dropped** — no crash, no log, no error, the
card simply never appears and there is no record of it:

- The **posting notification channel** must be `IMPORTANCE_HIGH`. `LOW`/`DEFAULT` gets minimised and
  never reaches the island.
- **Real, non-empty** `setContentTitle`/`setContentText`. Don't `setSilent(true)` and don't leave
  content blank — an empty-content SuperX post is treated as invalid and dropped.
- `operation = 0` in the bundle (create/update). A non-zero "update" operation on a card that doesn't
  exist yet is also dropped.
- `notification.superx.displays` set to a real bitmask, e.g. **65809** = notification (1) | lockscreen
  (16) | statusbar (256) | AOD (65536). `0` = shown nowhere.
- **A content intent (`clickResp`) is required.** A SuperX post with no content/click intent is
  rejected outright — always supply one, falling back to just launching the source app if the
  original notification has none.
- **`island.superx.forceShow = true`.** Without it, a card can be *accepted* (it exists, e.g. visible
  via `dumpsys notification_manager`) but never actually surfaces on the pill — it looks exactly like
  "the app did nothing," which is the most confusing failure mode.
- The island is **hidden while the posting app itself is in the foreground** — background the app (or
  check via `dumpsys`) to actually see a card while testing.
- **The notification's signing key does not matter.** Only the whitelisted `applicationId` matters for
  `setSuperXInfosSceneList`; a debug-signed build works identically to a release-signed one.

## 5. Status effects and animation

On the base template (4), `baseInfos` supports a couple of nice extras used by this app's payment
card:

- `iconStatusType` (0 = success, 1 = fail, 2 = error) — overlays an animated tick/cross on the card
  icon.
- `generatingStatus` (> 0) — a loading spinner overlay on the icon.
- `lightEffectInfo.mainColor` (needs its alpha byte set) — an island **edge glow** in that colour.

Combining these (spinner → tick, a beat apart, same card id) is how this app fakes an Apple-Pay-style
"Processing… → Paid ✓" animation out of two ordinary posts.

## 6. Practical gotchas found via testing

- **Card ids and scenes**: OriginOS merges/replaces same-scene cards, so if you post several distinct
  live things (e.g. two football matches) under the one granted scene, ending one mid-update can leave
  another half-rendered. This app scopes "replace the previous card" logic to same-purpose ids only.
- **A crowded island clips content.** When two cards are up, the reduced side card's content can be
  visually clipped — text needs to be short and unambiguous (e.g. a compact `"1-1"` instead of
  `"1 - 1"`) to survive.
- **Which card is in front**: the one whose `newNode` went up *last*, not the highest. A brand-new
  card isn't brought forward by its first post, only by an update that raises its node. The cat
  (`CatCard`) raises its node on every post to keep the front.
- **A new icon alone doesn't redraw the pill**; an update whose content text also changes does.
  `CatCard` toggles an invisible character in its text.
- **Animated icons**: the island (`com.vivo.island`, in `SystemUIPlugin.apk`) loads a resource
  icon with `Icon.loadDrawable` and itself starts an `AnimationDrawable` (`<animation-list>`) or an
  `AnimatedVectorDrawable`, so a frame-by-frame icon plays smoothly with no updates at all. An
  `animated-image` (`AnimatedImageDrawable`) isn't started. A bitmap icon is just a picture.
- **Changing the icon fades it**: the slot is an `ImageSwitcher` that shrinks and fades the old icon
  out and the new one in. Re-posting the same resource icon doesn't, but restarts its animation.
  So `CatCard` changes its icon only when the cat changes what it's doing.
- **The pill's width is fixed**: each half is at least `atom_is1and_min_width_half` wide, whatever
  is in it. `island.superx.capsule.width` is only honoured for vivo's own charging and low-battery
  islands.
- **The left slot needs an icon** (or two lines of text) or the card is dropped, and vivo draws a
  thin rounded border round a third-party app's left icon, even a transparent one, unless
  `island.superx.leftInfo.isRoundIcon` is true (the icon then sits 4dp nearer the edge). The right
  slot's icon has none. Icons are stretched to fill the slot, so keep every frame the same size.
- **`Settings.Secure` `current_island_state`** is 0 while the island is empty (2 with a card up), and
  `island_state_json` names the owning package. Neither changes while the posting app is in front.
- **A notification channel's importance cannot be raised after creation.** If you shipped a channel at
  `LOW` and need `HIGH`, you must create a channel under a new id — Android has no API to change an
  existing channel's importance.

## 7. Custom cards (template 7) and the flashlight card

### Your own layout

Since the island that came with OriginOS 7's December 2026 update (SystemUIPlugin 17.0.9.51), a
template 7 card opens as the big island card drawn from a `RemoteViews` the app sends. Nothing else
changes: same tag, scene (`NAVIGATION`), channel and pill keys as any other card.

- **Where the layout goes**: `notification.superx.customTemplate` (a `RemoteViews`). For a card
  posted with `notification.superx.islandNotify = true` the island reads
  `island.superx.customTemplate` inside the island bundle instead, with `island.superx.template = 7`.
  (`CustomSuperXTemplate.applyContent` in `SystemUIPlugin.apk`.)
- **`isSupportCustomFun(pkg, scene)` still returns false** for our package. The island doesn't ask
  it, so it doesn't tell you anything. The app goes by the island's version instead
  (`OriginOs.hasCustomCard`). A card the island refuses goes up again as the vivo card it was laid
  over (`oi_fallback_template`), and the app stops posting its own layouts until it restarts
  (`PlaygroundService.onRejected`, `BigCards.onRefused`). Older islands were never seen drawing one.
- **Size**: about the full width of the screen; the height is whatever the layout wraps to. With no
  background, the island's own black card shows through, corners included.
- **What a layout may hold**: only what `RemoteViews` allows (`LinearLayout`, `FrameLayout`,
  `ImageView`, `TextView`, `ProgressBar`, `Button`, `Chronometer`…). No custom views and no drag
  gestures, so nothing like vivo's flashlight slider.
- **No theme attributes**: the layout is inflated in SystemUI, so `?attr/…` (even the
  `?colorControlNormal` tint of a vector) doesn't resolve as in the app. Use plain colours and
  explicit styles (`@android:style/Widget.Material.ProgressBar.Horizontal`).
- **Taps work**: `setOnClickPendingIntent` on any view fires; a broadcast doesn't close the card.
- **Redraws need a text change**: the island only refreshes a card whose text changed, the same
  rule as the pill (§6). A post that changes nothing but the `RemoteViews` is ignored, so toggle a
  zero-width space in the content text, as `CatCard` and `BigCards.dress` do. Then it `reapply`s
  the new `RemoteViews` to the views it has, no fade, by the next frame or so. The other way round,
  a card posted often (the media card, every second) keeps the same text while nothing on it
  changed, and the island skips it.
- **A `Chronometer` ticks by itself** in the card, so a running time needs no redraw: the media
  card's elapsed time is one.
- **Animation needs a `ProgressBar`**: an `<animation-list>` in an `ImageView` stays on its first
  frame, but an indeterminate `ProgressBar` starts its own `indeterminateDrawable`, one-shots too.
  `RemoteViews` can't swap that drawable, so each animation is a layout of its own, put in with
  `removeAllViews` + `addView` (`CatCard`). Every redraw starts it over.

### Opening the big card on a tap, or by itself

By default a template 7 card opens like any other: the pill first, the big card when it's tapped.
`island.superx.islandClick = 1` changes the tap: the island sends `island.superx.clickResp` (and
`island.superx.rightInfo.clickResp` for the right side) instead of opening the card, and the app
opens it with `forceShowCard`. A tap reaches the app even when vivo has frozen it (below); the
island opening the card by itself doesn't, so the app couldn't keep it open.

`island.superx.forceShowCard = true` in the island bundle opens the big card on arrival, the way
vivo's AirPods card does, instead of only the pill. It isn't limited to system apps.

| Key | Meaning |
|---|---|
| `island.superx.forceShowCard` | open the big card |
| `island.superx.forceShowCardInt` | 0: folds back to the pill after 5 s, and opens only as the pill while the status bar is hidden or the phone is locked. 1: an "enhanced" card, vivo's flashlight card's kind: stays open until a tap outside it or the phone locks, goes ahead of other islands, opens over full-screen apps too, still not on the lock screen unless `island.superx.forceShowCard.keyguard` |
| `island.superx.collapseByOutsideClick` | a tap outside folds it back to the pill |
| `island.superx.callbackInfos` | a name for the card in what the island reports (below) |

With `forceShowCardInt = 0` the island folds the card after 5 s (`AtomIslandsDataController`),
whatever the app posts meanwhile; with 1 it never starts that timer. Either way a redraw (text
changed) posted without `forceShowCard` folds an open card at once, so send it with every post
while the card should stay open.

**Knowing when it folds.** The island writes its state to two secure settings any app can read and
watch with a `ContentObserver`: `current_island_state` (4 while a big card is open, 2 a pill, 0
nothing) and `island_state_json`, the last change: `{"sourcePackageName", "callbackInfos",
"state", "islandBaseState", "reason", "regionLeft"...}`. A card of yours has just opened when the
first is 4 and the second has `"state": 2` and names your package and `callbackInfos`. (Its
`vivo.intent.action.ISLAND_STATE_CHANGED` broadcast, which vivo's flashlight card follows, needs
a signature permission.)

**vivo freezes the app.** A background app's process is frozen (`cgroup.freeze`) anywhere from
3 s to a minute after it last did something, foreground service or not. Frozen, it gets nothing:
`Handler` timers stop, `ContentObserver` calls are dropped (not delivered on thaw), a
`JobScheduler` content-trigger job waits for the bind, and an `AlarmManager` alarm stays overdue.
What does wake it: a tap on one of its `PendingIntent`s (card buttons, `islandClick = 1`), a
notification the listener receives, a system broadcast.

So for a card of ours:

- **Ending**: a card that goes some time after its last post carries
  `Notification.Builder.setTimeoutAfter`, which the system runs frozen or not; `PlaygroundService`
  takes it as `oi_timeout_ms`. The app's own timer ends it sooner when it's awake.
- **A fold while frozen**: while one of our cards is open, `BigCards` wakes the app every 5 s on
  a `SystemTimer` (below) to look at the island again, so the fold is seen within seconds and the
  card goes as it should. The notification listener also looks on every notification
  (`BigCards.onIslandChanged`), and a card that arrives catches up quietly first (`BigCards.sync`),
  so a stale "open" doesn't fold the new one. Failing all that, an open card that ends by itself
  carries a 1-minute timeout from its last post or tap.

- **A card that went** (its timeout, a swipe, "Stop all") is forgotten before the island is
  looked at again (`BigCards.cardGone`, from the listener's removal): otherwise the fold that
  follows would post it once more.
- **A card that has to change later** (a goal's few seconds on the pill ending) can't count on
  a `Handler`. It also posts a quiet notification (`SystemTimer`, an `IMPORTANCE_MIN` channel) with
  `setTimeoutAfter`: when the system takes it down, the removal reaches the notification listener,
  which wakes the app, and the change goes out. Seen frozen: the timer notification removed by its
  timeout (reason 19), the card updated 44 ms later.
- **"Hide after"** (the user's limit for cards that aren't ongoing) doesn't apply while the user
  holds a big card open (`forceShowCard` with `cardStaysOpen`); the card's own timing does.

A partial wake lock doesn't keep the app from being frozen: vivo freezes it anyway and disables
the lock (`dumpsys power`: `DISABLED … isFrozen=true`).

`BigCards` holds all of this for the cards that have a layout of their own: headphones
(`EarbudsCard`), charging, login codes, media, live scores (a scoreboard with each side's scorers
and red cards, quarters or sets), payments and rides. The "Big cards" setting picks the pill first
(default), opening by itself when the card arrives (headphones, charging, codes, payments), or
vivo's cards as before.

### The flashlight card (template 1000)

The flashlight card that OriginOS 7 shows itself is an ordinary SuperX notification from
`com.android.systemui` (`FlashlightSuperXMsgManager`): template **1000**, scene `FLASH_LIGHT`,
`island.superx.business = BUSINESS_SYSTEM_ICON`, `island.superx.callbackInfos =
SteplessFlashLight_scene`, `forceShowCard` when opened. The island maps 1000 straight to a layout of
its own (`FlashLightPanelSuperXTemplate`: the beam, the arc brightness slider, the power button),
and the notification carries nothing but the pill's icon and "On". So template 1000 can only ever
show vivo's flashlight; it isn't a way to draw anything else.

