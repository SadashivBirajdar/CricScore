# CricScore

**Ball-by-ball cricket scoring, live match updates, and tournament insights for Android.**

CricScore helps you manage teams, score matches, and follow tournament standings in one app. Built with Kotlin and Jetpack Compose, it uses Room for local storage and optionally connects to Firebase for shared live scoring.

## Features

- **Ball-by-ball scoring:** Record runs, extras, and wickets with live commentary.
- **Detailed match views:** Switch between Live, Scorecard, Squads, and Overs.
- **Scoring corrections:** Edit or undo deliveries, with scores and statistics recalculated.
- **Team and player management:** Create profiles, manage team membership, and select playing squads.
- **Tournaments:** Admin-only creation and deletion, league standings, and a top-four playoff bracket.
- **Live match video:** Share a YouTube Live broadcast with viewers in the match's Video tab.
- **Player statistics and rankings:** Compare batting and bowling performances.
- **Custom power overs:** Double runs and apply a five-run team penalty for each wicket.
- **Shared live scores:** Use Firestore to publish matches for viewers without requiring sign-in.
- **Role-based access:** Administrators approve scorers; signing in alone does not grant editing access.

## Screenshots

<p align="center">
  <img src="docs/screenshots/home.png" width="220" alt="CricScore home screen with recent matches">
  <img src="docs/screenshots/points-table.png" width="220" alt="Tournament points table and match list">
  <img src="docs/screenshots/live-scoring.png" width="220" alt="Live match scoring and scorecard">
</p>
<p align="center">
  <img src="docs/screenshots/overs.png" width="220" alt="Match overs and delivery summaries">
  <img src="docs/screenshots/teams.png" width="220" alt="Teams list with team logos">
</p>

> CricScore includes custom playing rules and does not implement every Law of Cricket. See [Scoring rules](#scoring-rules) and [Known limitations](#known-limitations) before using it for a competition.

## Contents

- [Getting started](#getting-started)
- [Firebase setup](#firebase-setup)
- [Using the app](#using-the-app)
- [Scoring rules](#scoring-rules)
- [Standings, statistics, and rankings](#standings-statistics-and-rankings)
- [Data and synchronization](#data-and-synchronization)
- [Architecture and tech stack](#architecture-and-tech-stack)
- [Tests](#tests)
- [Known limitations](#known-limitations)

## Getting started

### Requirements

| Requirement | Configuration |
|---|---|
| Android Studio | A version compatible with Android Gradle Plugin 9.5.3 |
| Android SDK | Compile SDK 37, minor API level 1; target SDK 37 |
| Device or emulator | Android 8.0 (API 26) or later |
| Gradle JVM | Java 25, as specified in `gradle/gradle-daemon-jvm.properties` |
| Firebase | Optional for local viewing; required for shared live scoring |

Use the included Gradle wrapper. Java source compatibility is set to Java 11; this is separate from the JVM used to run Gradle.

### Build and run

1. Clone the repository:

   ```bash
   git clone https://github.com/SadashivBirajdar/CricScore.git
   cd CricScore
   ```

2. Open the project in Android Studio and let Gradle sync. Install the required SDK components if prompted.
3. For shared live scoring, complete [Firebase setup](#firebase-setup) before building.
4. Select the `app` run configuration and an emulator or connected device, then click **Run**.

You can also build a debug APK from the terminal:

```bash
./gradlew assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

### Build modes

| Build | Behavior |
|---|---|
| Firebase configured | Displays cloud data. Approved scorers can edit online; viewers can follow published scores. |
| Debug without Firebase | Displays local Room data. The account screen also provides a local demo admin login. |
| Release without Firebase | Displays local data read-only. Sign-in and scoring are unavailable. |

The debug demo edits data on that device only. It cannot share scores, manage cloud scorers, or grant Firebase privileges. Sign out to return to view-only mode. Demo access is disabled in release builds and when Firebase is configured.

## Firebase setup

### 1. Connect your Firebase project

1. Create a Firebase project. The Spark plan can be used, subject to its quotas.
2. Register an Android app with package name `com.sadashiv.cricscore`.
3. Download `google-services.json` and place it at:

   ```text
   app/google-services.json
   ```

4. Create a **Firestore Standard** database.
5. In **Firebase Storage**, create a bucket if you want scorers to upload team logos.
6. In **Firebase Authentication**, enable the **Email/Password** sign-in provider.

The build applies the Google Services plugin when the configuration file is present. Use your own Firebase project when running a fork.

> `google-services.json` contains client project configuration, not an administrator password. It does not replace access controls. Never put service-account keys, passwords, or signing credentials in the app or repository.

### 2. Deploy Firestore rules

Publish [`firestore.rules`](firestore.rules) and [`storage.rules`](storage.rules) through the Firebase console, or use the Firebase CLI:

```bash
firebase deploy --only firestore:rules,storage --project YOUR_PROJECT_ID
```

Deploy the current rules before using online team management, including renaming/deleting teams, custom team logos or player photos, and deferred match sync. Firebase Storage rules allow public reads and restrict image uploads and deletion to approved scorers; uploads must be JPEG, PNG, or WebP and no larger than 5 MB. If you have not created a Storage bucket, deploy only Firestore rules with `firebase deploy --only firestore:rules --project YOUR_PROJECT_ID`.

> Published matches, players, and teams are publicly readable under these rules. Do not upload private information.

The seven bundled team logos are defaults for Royals, Phoenix, Mavericks, Lions, Knights, Kingsmen, and Warrior. An approved scorer can add, replace, or remove a team logo in **Teams → Edit**. Custom logos are stored in Firebase Storage and their references are shared through Firestore; in local demo mode, custom logos are saved only on that device. Other teams can also use custom logos.

Player profiles show initials until a scorer selects a photo from the gallery in the player editor and taps **Save player**. CricScore previews supported images and resizes them to JPEG before saving. Custom player photos are shared through Firebase Storage in Firebase builds; in local demo mode, they remain on that device.

### 3. Bootstrap the first administrator

1. Create a user with an email address you control in Firebase Authentication.
2. Copy that user's UID.
3. In the Firestore console, create an empty document at `admins/<USER_UID>`.
4. Rebuild and install the app, then sign in using that user's credentials.

Administrator access is granted by the UID document, not by a particular email address. The app cannot create or modify administrator roles. Additional administrators must be provisioned by a trusted administrator through the Firebase console.

### 4. Approve scorers

| Role | Access |
|---|---|
| Viewer | View published scores and profiles without signing in |
| Registered user | Verify their email and request scorer access |
| Approved scorer | Score matches, manage players and teams, and publish match video |
| Administrator | Manage scorer access, create or delete tournaments, seed playoffs, and publish match video |

Use **Login as scorer or admin** on Home or in the toolbar menu. A registered user must verify their email before requesting scorer access. Administrators manage requests through **Manage scorers**.

Administrator and scorer permissions are separate: an administrator who wants to score must also request and receive scorer approval. Existing `scorers/<UID>` documents remain valid; entries without an email are displayed by UID.

Firestore rules enforce permissions independently of the interface. Only approve trusted scorers: cricket scoring logic is enforced by the app.

## Using the app

### Navigation

The bottom navigation provides **Home**, **Matches**, and **Teams**. Home contains shortcuts to **Tournaments**, **Players**, **Stats**, and **Ranking**. Account options are available from the Home toolbar menu.

### Manage teams and players

- Create player profiles in **Players** and teams in **Teams**. Teams can be created before adding players.
- Open a team to add or remove registered players. The picker stays open and marks existing members.
- A player can belong to one team at a time. Moving an assigned player requires confirmation.
- Removing a player from a team retains their profile and existing match rosters.
- Approved scorers can edit or delete players and teams from their lists.

Profile edits do not rewrite past match identities or squads. Renaming a team updates current player assignments, but historical matches, statistics, and standings retain the original name.

Tap a player in **Players**, or a batter/bowler name in the live or full scorecard, to open their profile. The profile shows their photo first with their name beside it, with **Batting** and **Bowling** statistics automatically covering all tournaments, without team details or a tournament selector. Matches count completed league/playoff appearances in the playing squad, including players who did not bat or bowl. Batting includes runs, highest score, average, strike rate, scoring rate, boundaries and milestones; bowling includes overs, wickets, best figures, average, economy and strike rate.

Historical rosters store names rather than player IDs. Career profiles combine the same name across teams and tournaments; if registered players share a name, statistics are restricted to the selected team. Deleted players can still be opened from historical scorecards without a registered photo. Renaming a player does not link their previous name automatically.

Online team renames support up to **450 assigned players**. Do not import data or modify the team through an older app version while renaming it.

Deleting a team retains player profiles and historical match rosters while clearing current assignments. In Firestore, assignments are cleared in separate transactions. If deletion is interrupted, review the team and retry. Avoid imports or edits through an older app version during deletion.

Admins can open **Login as scorer or admin → Reset default teams** and confirm to move the 56 bundled players back to their original seven teams, overriding manual team assignments. Missing default teams and players are recreated. Existing photos, roles, custom players, teams, and historical matches are preserved. Players are matched by name, ignoring case and surrounding spaces; a renamed default player is treated as a custom player, and duplicate default names must be resolved first. Online resets require a connection and the updated Firestore rules. Avoid concurrent player/team edits during the reset; if interrupted, retry to finish.

### Set up and score a match

1. Choose two registered teams, **2-11 players per side**, and which team bats first.
2. Select exactly the requested number of playing members if a team has a larger roster.
3. Choose an active tournament to create a league match, or leave the match **Unassigned**. An approved scorer can attach an existing unassigned match to a tournament before playoffs are seeded.
4. Select the striker and non-striker at the beginning of each innings.
5. At the start of each over, select the bowler. Overs are normal by default; you may choose one power over per innings.
6. Record deliveries and select a new batter after a wicket when another delivery is needed.

Batting order is chosen during play, not determined by roster order.

| Match tab | What it shows |
|---|---|
| Live | Current match information, delivery commentary, and completed-over summaries |
| Scorecard | Independently expandable innings with batting/bowling row dividers and run rate (RR) |
| Squads | The match's selected players |
| Overs | Completed overs and the current in-progress over |
| Video | Shared YouTube Live player and a link to watch on YouTube (Firebase only) |

Over summaries include wides, no-balls, and any power-over deductions. Delivery badges highlight boundaries, extras, and wickets using the actual team-score change: a four in a power over appears as **8**. Wickets take color precedence, while badges still show extras.

Each innings scorecard starts expanded. Tap its heading to collapse or expand the player details; the total, overs, and RR remain visible. RR uses total innings runs (including extras and power-over adjustments) multiplied by six, divided by legal balls bowled, and shows `-` before the first legal ball.

The **Fall of wickets** section in each innings lists the score, dismissed batter, and overs at each wicket, in order. Wickets on wides or no-balls do not advance the legal-ball count. Scores include runs and any power-over deductions on the dismissal delivery and recalculate after edits or undo.

An innings shows a separate **Power overs** section only after a power-over delivery is recorded, showing the over number, runs including extras before and after doubling, deductions of five runs per wicket (only when wickets fall), and the final total added to the score. It updates during the over and after corrections or undo, and disappears if all power-over deliveries are removed.

### Broadcast live video

Start a public or unlisted stream using a YouTube channel with live streaming enabled, then paste its URL or video ID in **Match → Video → Publish video** as an approved scorer or admin. All viewers of the match can watch without signing in to CricScore. If YouTube blocks embedded playback, viewers can choose **Watch on YouTube**. Remove video clears the link for viewers; end the broadcast in YouTube separately. CricScore does not capture or upload camera video, and an unlisted stream link shared here is publicly readable.

### Correct a delivery

Use **Edit delivery** to change runs, extra type, or dismissal while retaining the bowler, batters, and power-over choice. Set runs to zero or dismissal to `NONE` to remove that part of the delivery. Corrections must satisfy the same rules as new deliveries.

**Remove delivery** or **Undo** removes the entire latest delivery. Repeat Undo to reverse earlier deliveries, including across innings or after a result. Scores, commentary, statistics, and rankings are recalculated.

## Scoring rules

### Extras and dismissals

Supported extras are wides, no-balls, byes, and leg byes. Supported dismissals are bowled, caught, lbw, stumped, hit wicket, and run out.

- Wide runs are entered **in addition to** the automatic wide.
- No-ball runs are bat runs **in addition to** the automatic no-ball.
- No-balls do not create free hits. Only run outs are supported as dismissals on a no-ball delivery.
- Bowling figures exclude byes, leg byes, and power-over wicket deductions.
- Run outs do not count as bowler-credited wickets.

### Custom power overs

Every over is normal by default. At the start of an over, a scorer may choose to make it the innings' single power over. Once a power over has started, the power option is disabled for the rest of that innings; the second innings has its own independent choice. Undoing the first delivery of a power over makes the choice available again.

| Rule | Power-over behavior |
|---|---|
| Runs | All runs, including extras, are doubled |
| Wickets | Each wicket deducts five runs from the team total |
| Individual figures | The wicket deduction is not charged to the batter or bowler |
| Team total | Can become negative |
| Changing the choice | Fixed after the first delivery, including a wide or no-ball; undoing that delivery allows reselection |
| Availability | One power over per innings; all other overs are normal |

Older matches retain their original roster-order batting and preset power-over rules.

## Standings, statistics, and rankings

### Points table

Open **Tournaments** on Home to select a tournament and view its matches and league standings. Teams appear once included in a league match, even before it finishes.

| Result | Points |
|---|---|
| Win | 2 |
| Tie | 1 |
| Loss | 0 |

Teams are ordered by points, then net run rate (NRR), then name. Only completed **league** matches contribute points or NRR; playoff matches never do.

```text
NRR = (total runs scored * 6 / total legal balls faced)
    - (total runs conceded * 6 / total legal balls bowled)
```

NRR uses team totals including power-over adjustments. An all-out innings uses its full scheduled overs; a successful chase uses the actual legal balls faced. NRR is unavailable when either aggregate ball count is zero. No-result matches and revised targets are not supported.

### Manage tournaments and playoffs

With the updated Firestore rules deployed, admins can select **Add tournament** on the Tournaments screen. For older tournaments created from match labels, select the existing tournament and choose **Manage** to enable scheduling and playoffs without losing its scores.

Once league fixtures are completed and synced, an admin chooses **Seed playoffs**. The top four are fixed into semifinals (1 vs 4 and 2 vs 3). Scorers set up each fixture from the bracket, and completed semifinal winners fill the final; the final winner appears as champion. If a playoff is tied, record the winner of the tie-break played outside the scorecard. Semifinal scores lock when the final is created. Tournament creation, playoff scoring, and bracket scheduling require a connection.

**Delete tournament** permanently removes its league and playoff scorecards, video links, standings, and tournament player stats; it leaves player profiles and teams intact. If interrupted, an admin can use **Resume deletion**. A deletion marker prevents pending scores from recreating the tournament and reserves its old name. Update all scorer devices before deleting a tournament.

### Player statistics

Statistics and rankings use **completed league and playoff matches** for the selected tournament and recalculate after scoring, undo, or tournament assignment. They use the scorecard's doubled power-over runs and bowling figures.

| Metric | Calculation or qualification |
|---|---|
| Batting average | Runs divided by dismissals; not-outs do not add a dismissal |
| Batting strike rate | Runs per 100 balls; leaderboard minimum of 12 balls faced |
| Bowling economy | Runs conceded per six legal balls; leaderboard minimum of six legal balls |
| Bowling average and strike rate | Require at least one bowler-credited wicket |
| Fifties | Individual innings scores of 50-99 |
| Hundreds | Individual innings scores of 100 or more |

Tournament, player, and team names are matched case-insensitively after trimming. Statistics combine players with the same name on the same team; a player appearing for a different team is counted separately.

### Custom rankings

These are CricScore-specific rankings, not official ratings:

```text
Batting points = runs + strike rate / 10
Bowling points = 25 * wickets + 2 * max(0, 12 - economy)
```

Batters need at least **12 balls faced**; bowlers need at least **six legal balls**. Rankings sort by points descending, then player name and team.

## Data and synchronization

### Local storage and imports

On a fresh installation, Room is seeded with **56 players across seven teams**, defined in [`DefaultPlayers.kt`](app/src/main/java/com/sadashiv/cricscore/data/DefaultPlayers.kt), without role tags. Editing or deleting these profiles does not cause them to be re-added on reopening.

This project currently has no Room migration paths. Install fresh to use the current schema; upgrading an app with an older local database requires adding an explicit Room migration first. No destructive fallback is configured. A fresh Firebase-configured install reads cloud matches, players, and teams from Firestore; Firestore data is not affected by reinstalling the app. Uninstalling or clearing app data removes only local data.

Firebase builds display existing cloud data; local profiles are not automatically published or used to replace cloud profiles. To publish local data:

1. Sign in as an approved scorer on the device containing the local data.
2. Select **Import local data**.
3. Make subsequent changes online.

Teams are published by name. Each local player and match is imported once per installation, and retries skip previously imported items. Importing from another device can create duplicates; imports do not deduplicate profiles by name or delete cloud profiles.

The original Room data stays on the device. Later local edits are not synchronized to imported items. Firestore is the source of truth in configured builds; apart from the deferred match-save queue below, this is **not automatic two-way synchronization**.

### Connectivity and concurrent scoring

Scorers need current approval to edit. Disconnected viewers may see cached scores with a warning; those scores can be stale.

Online transactions apply concurrent deliveries to the latest score when still valid. An action is rejected if the innings, batters, bowling rules, or prior delivery history changed in a way that makes it unsafe. Editing and undo require the same delivery history the scorer saw. Check the latest score before retrying.

Two scorers can still enter the same real-world ball twice. Coordinate who records each delivery.

If saving a match fails because Firestore is temporarily unavailable or its write quota is exhausted, CricScore keeps the latest match snapshot in the device's Room database and marks the match as waiting to sync. Further changes to that match replace its queued snapshot, rather than adding one queued write per delivery. WorkManager retries when the device has network access, including after a daily quota reset. Keep the app installed and sign in with an approved scorer account for the queued match to sync.

When multiple devices have pending versions of the same match, the snapshot with the latest saved timestamp wins and replaces the older version. This is last-write-wins, not a merge: deliveries on the losing version may be discarded. Unsynced match snapshots remain on their originating device until successfully uploaded or superseded by a newer cloud version. This deferred-save queue covers matches only; player, team, and scorer-management writes still require Firestore to accept the operation.

### Firebase usage and limits

- Each recorded delivery, correction, or undo commits one match-document write.
- Deferred updates are coalesced to one latest snapshot per match per device, but syncing multiple matches still takes one Firestore document write per match.
- Creating teams or matches, updating profiles, and importing data use additional writes.
- Imports use one write per new team and two per new player or match.
- Public listeners and security-rule checks consume reads.
- Delivery history is stored inside the match document, which is subject to Firestore's **1 MiB document limit**.

Monitor [Firebase quotas](https://firebase.google.com/docs/firestore/quotas). Live updates and scorecard availability can stop when the available quota is exhausted.

### Application identity

The application ID is `com.sadashiv.cricscore`. Android treats it as a different app from earlier builds using `com.sadashiv.myapplication`; their local matches and profiles are not automatically transferred.

## Architecture and tech stack

CricScore follows **MVVM** with separate domain, data, and presentation layers.

```text
app/src/
|-- main/java/com/sadashiv/cricscore/
|   |-- MainActivity.kt      # Wires repositories and the ViewModel
|   |-- domain/             # Cricket rules, models, and repository contracts
|   |-- data/               # Room, Firestore, and serialization
|   `-- presentation/       # Compose screens, ViewModel, and UI state
|-- debug/                  # Local demo login implementation
|-- release/                # Demo-disabled release implementation
|-- test/                   # JVM unit tests
`-- androidTest/            # Device and database tests
```

| Area | Technologies |
|---|---|
| Language | Kotlin |
| Interface | Jetpack Compose, Material 3 |
| State and asynchronous work | ViewModel, coroutines, Flow |
| Local persistence | Room, KSP |
| Cloud services and retry | Firebase Authentication, Cloud Firestore, WorkManager |
| Testing | JUnit, coroutine test utilities, AndroidX Test, Espresso |
| Build | Gradle Kotlin DSL, version catalog |

Dependency versions are maintained in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

## Tests

Run JVM unit tests:

```bash
./gradlew testDebugUnitTest
```

Run instrumentation tests with an emulator or device connected:

```bash
./gradlew connectedDebugAndroidTest
```

The test sources cover cricket rules, match timelines, tournament statistics and standings, ViewModel behavior, and Room persistence.

## Known limitations

CricScore does not yet support:

- Byes or leg byes on a no-ball.
- Penalty runs other than the custom power-over wicket deduction.
- Retirements, substitutions, or declarations.
- Multiple dismissals on one delivery or unusual dismissal types.
- Fielder attribution.
- Interruptions, no-result matches, or revised targets.
- Every boundary, overthrow, or run-out crossing scenario.

Use another scorer when these cases or official competition compliance are required.
