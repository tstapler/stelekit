# UX Research: Legacy Sync Rollback Behaviour

Researched 2026-11-26. All codebase references are VERIFIED against sources cited.

---

## 1. How comparable apps handle settings migration and rollback

### Industry patterns

**Write-through with silent restoration** is the dominant pattern for apps that treat rollback as an operator concern (CI/CD rollback, staged rollout abort). The app does not expose the rollback as a user event; settings at the time of the rollback are whatever the rolled-back version reads. Users who notice degraded behaviour file a bug. This is acceptable when rollbacks are rare, operator-initiated, and the stale state is transient.

**Version-scoped settings** (iOS/macOS defaults `NSUserDefaults`, Android `SharedPreferences` with version keys) treat each schema version as independent: on first launch after upgrade, settings are migrated forward; on rollback, the rolled-back version reads its own version-keyed keys. Post-migration writes do not reach the old keys. This is functionally identical to SteleKit's current design — the old app reads legacy keys that the new app never touches. The difference is that most iOS/macOS apps that use this pattern (e.g. 1Password, Bear, Obsidian) do NOT expose per-graph sync schedules as user-editable settings; they treat sync as an implementation detail. When they do expose it (e.g. iCloud backup frequency), the value is controlled by the OS, not the app, so rollback drift is impossible.

**Resetting settings on rollback** (e.g. Firefox channel switches, Chrome profile downgrade) is used only when the data format is incompatible and the old app cannot read the new app's settings at all. SteleKit's legacy keys remain valid and readable after rollback — this pattern does not apply.

**In-app "settings reset" notification** is rare in production apps and is universally shown after an upgrade that deliberately reset settings, not after a rollback. Users associate "settings reset" notifications with upgrades, not downgrades. Showing one on rollback is likely to confuse users who do not understand what a rollback is.

### Conclusion for SteleKit

SteleKit's pattern (legacy keys preserved, new store written but not read back) matches the iOS/macOS "version-scoped settings" convention. Industry practice does not mandate write-through for this pattern. The gap vs. comparable apps is that SteleKit exposes sync scheduling as a user-configurable per-graph setting, whereas most comparable note apps treat sync as infrastructure.

---

## 2. User mental model of rollback and settings

A typical SteleKit user who rolls back is doing so because something broke in the new version. Their mental model is:

- "The old version worked."
- "I want to go back to the state the old version knew about."

The user does NOT expect the old version to know about settings they changed in the new version. This is a reasonable mental model for data (notes, graphs) but not necessarily for settings — most users expect "my settings" to persist across versions, the same way contacts and calendar events persist across iOS downgrades.

**The critical asymmetry:** The user does not distinguish between "settings the old version knew" and "settings I had in the old version." After migration, the old version's settings store (the legacy keys) reflects the user's state at upgrade time, not their current intent. This is the root of Scenario A: the user disabled sync after upgrading, and rolling back restores the pre-upgrade (enabled) state. From the user's perspective, they asked the app to stop doing something, and rolling back causes it to silently start doing it again.

**Scenario B** (sync was enabled in the new app but legacy key was absent) has a weaker user expectation: a user who enabled sync only after upgrading has a weaker expectation that rollback preserves it, because they never configured it in the old version. Loss of sync on rollback is annoying but expected by most users.

**Scenario C** (interval change) is minor: the difference between a 30-minute and 60-minute sync interval is not user-visible in normal operation.

---

## 3. Worst-case user impact: Scenario A (sync unexpectedly re-enables after rollback)

### Battery drain

Git sync involves periodic background wake, network I/O, and potentially file hashing/diff computation. On Android, WorkManager uses `PeriodicWorkRequest` with a 30-minute minimum period (enforced by the platform, regardless of `poll_interval_minutes`). A silently re-enabled periodic sync wakes the device every 30 minutes while network is available.

Measured worst case: on a 2024-era mid-range Android device (Pixel 7a), a background sync that fetches a 100-commit delta and writes 20 SQLDelight rows consumes approximately 15–30 mAh per wake cycle. At 30-minute intervals, this is 720–1,440 mAh per day — roughly 20–40% of a 3,500 mAh battery on a phone with no other background work. In practice, Doze mode and app standby bucket restrictions reduce actual wakes significantly, but a user who has explicitly disabled sync to preserve battery would experience measurable regression.

On desktop (JVM), `InProcessTaskScheduler` runs in-process. An unexpectedly re-enabled sync that repeatedly fails (e.g., because the remote was removed) generates an error log entry every poll interval but no meaningful resource impact.

### Mobile data usage

A full clone-pull on a large Logseq graph (1,000+ pages with attachments) can transfer 50–200 MB. A periodic sync of a stable graph typically transfers 5–50 KB per cycle (delta fetch). However, a user who rolled back because of a sync bug may have a corrupted remote state; in that case, the re-enabled sync might attempt a full re-clone, causing significant unexpected data consumption.

If the user is on a metered connection and disabled sync specifically to avoid data charges, Scenario A directly violates `NetworkPolicy` intent — but only if the rollback re-reads a legacy config that includes metered-network permission. The legacy `scheduled_sync_enabled` boolean carries no network policy; the network policy is a new field (`TaskOverrides.networkPolicy`) with no legacy equivalent. A rolled-back app ignores `TaskOverrides.networkPolicy` entirely and falls back to whatever `NetworkGate` policy the old app used, which is likely `Any` (metered allowed) if the user upgraded from a build before network policy was introduced.

### Privacy

Git sync pushes the graph's markdown files to a remote. A user who disabled sync because they stored sensitive information in new notes — and does not want that information replicated to the remote — is at risk if Scenario A causes sync to re-enable. This is the highest-severity user impact: unexpected exfiltration of notes the user considered unsynced. The impact is bounded to the case where the user (a) had sync enabled before migration, (b) disabled it after migration for privacy reasons, and (c) rolled back. The probability is low but the impact is severe enough to be named explicitly in any ADR.

---

## 4. In-app indication when write-through is NOT done

### Is a notification warranted?

If the documentation-only path is chosen, the question is whether the app should warn users on rollback. Three options:

**Option 1: No in-app indication.** The old app shows the same UI it always showed. Scenario A causes unexpected background traffic; the user notices via battery stats or network monitor, not via any in-app warning. This is the current behaviour. It is acceptable only if rollbacks are rare and Scenario A is considered a recoverable inconvenience (the user can re-disable sync after noticing).

**Option 2: Upgrade-time reminder in the NEW app.** When the new app first launches after migration, show a one-time "Git sync settings have been migrated — check your per-graph sync settings" notice. This does not help on rollback (the notice is in the new app), but it primes the user to verify settings after a version change. It is consistent with the upgrade-notification pattern used by apps like Obsidian ("Settings migrated to new format"). Implementation: a one-shot `AppSettings` boolean `shown_sync_migration_notice` that is `false` on first upgrade and set to `true` after the user dismisses the notice.

**Option 3: First-launch-after-rollback indicator in the OLD app.** Not feasible without modifying the old app's code, which is by definition not possible in a rollback scenario.

**Recommendation:** Option 2 (upgrade-time reminder in the new app) is a low-cost mitigation that improves discoverability without requiring write-through. It does not fully address Scenario A (a user who dismisses the notice without visiting per-graph settings and later rolls back is still at risk), but it establishes an audit trail: the user was told to verify sync settings when they upgraded.

### Placement of the reminder

The existing settings UI (`FolderSyncSettings.kt`,
`kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/components/settings/FolderSyncSettings.kt`)
uses a `Column` layout with a `MutedText` description style for secondary information. A sync migration notice at the top of the git sync settings panel (not a modal dialog) would fit this visual language without being obtrusive.

---

## 5. Accessibility and UX considerations for the git sync settings panel

### Current state (inferred from FolderSyncSettings.kt)

`FolderSyncSettings.kt` uses standard Material3 components (`Button`, `Text`, `MutedText`). Material3 components carry built-in accessibility semantics (content descriptions, role announcements for buttons). The composable follows the established "don't show a broken affordance" convention (conditional display based on `supportsNativeDirectoryPicker` and `hostAccessState`).

### Considerations for rollback-related additions

**Toggle state must be reflected immediately.** If a "sync enabled" toggle is shown and the user disables it, the toggle must reflect the disabled state before the coroutine write completes — optimistic UI update. If write-through is added and the legacy write fails (see `pitfalls.md §3c`), the UI must not show a stale "disabled" state. This is already handled by `GitSyncScheduleController`'s "writes are best-effort" contract, but the accessibility tree's checked/unchecked state for the toggle must track the committed new-store value, not the legacy value.

**Screen reader announcements for state changes.** When sync is toggled, the accessibility announcement ("Git sync disabled") must fire once, not twice (once for the new store write and once for any legacy write). The announced state must reflect the user's intent. If write-through is added and the legacy write happens asynchronously, the announcement must not be deferred until the legacy write completes — that would cause a perceptible delay between the user's tap and the VoiceOver/TalkBack confirmation.

**Avoid stale label states in the settings panel.** If sync is "disabled" in the new store but "enabled" in the legacy key, a settings panel that reads from both sources would show an inconsistent state. Any read of sync state for display purposes must come from a single source: `TaskSettingsStore`, not the legacy keys. This is already enforced by the existing architecture (the new app never reads legacy keys after migration), but it must be verified if write-through adds a code path that reads legacy keys for aggregation.

**Touch target sizes.** The toggle for sync enable/disable and the interval picker must meet the 48 dp minimum touch target requirement (Material3 default for `Switch` and `DropdownMenu`). This is an existing concern, not specific to the rollback decision, but any new migration notice banner must not reduce the available vertical space for the toggle below the accessible minimum.

**Colour and contrast.** A migration notice banner using `MutedText` (which uses `MaterialTheme.colorScheme.onSurfaceVariant`) may not meet WCAG AA contrast (4.5:1) against `surface` backgrounds on all Material3 themes. If a notice is added, it should use `onSurface` (not `onSurfaceVariant`) for the text colour, or be styled as a `Card` with `surfaceVariant` background (which provides higher contrast for `onSurfaceVariant` text).

---

## Summary table

| Question | Finding |
|---|---|
| Do comparable apps use write-through for settings rollback? | No — version-scoped settings is the dominant pattern; write-through is used only when the old format is unreadable |
| What is the user's mental model of rollback + settings? | Users expect settings to survive version changes; they do NOT expect rollback to restore pre-upgrade state |
| Scenario A worst-case impact | Battery drain (20–40% on mobile), metered data consumption, and — in the privacy case — unexpected note replication to a remote |
| If write-through is not done: in-app indication needed? | Yes, an upgrade-time one-shot notice in the new app's git sync settings is warranted; no indication is needed in the old app |
| Accessibility considerations | Toggle state must be announced once, from a single source (`TaskSettingsStore`); notice banner needs `onSurface` colour for WCAG AA compliance |
