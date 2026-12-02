# Contributing to ScatterMaster

1. Fork the repository and create a feature branch from `main`.
2. Keep sync schema changes (`CaptureEntry`, `ClassificationTrace`, `DailyRitual`, `RitualCheckIn`, `MilestoneReward`, `SyncEnvelope`) synchronized between:
   - Android: `app/src/main/java/com/scattermaster/app/data/model/ScatterModels.kt`
   - macOS: `ScatterMasterMac/Sources/ScatterMasterCore/Models.swift`
3. Run both test suites before opening a pull request:
   - Android: `./gradlew testDebugUnitTest assembleDebug lintDebug`
   - macOS: `cd ScatterMasterMac && swift build && swift test`
