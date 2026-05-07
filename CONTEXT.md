# Developer Context: Bajaj Freedom BLE Project

This document provides essential technical context for AI agents or developers continuing work on this codebase.

## 🧠 Core Architecture
The app revolves around a centralized **BLE Service (`BleService.kt`)** which manages a single persistent GATT connection to the bike's instrument cluster.

### 1. The Unified GATT Queue
**Crucial**: The bike's hardware cannot handle concurrent GATT reads/writes.
- All operations must be enqueued via `writeCharacteristic` or `readCharacteristic`.
- The `processNextOp` function handles serialization with a **minimum 80ms delay** between calls.
- **Never** call `mBluetoothGatt?.writeCharacteristic` directly; always use the `Companion` methods in `BleService`.

### 2. Protocol Secrets
- **Status Packets (`CallFrame.phoneStatusNew`)**: Must be exactly **26 bytes**. If this size changes, GATT writes will fail immediately.
- **Volume Byte**: The bike expects a raw value (0-15) in the lower 4 bits of the status byte. Do NOT apply any bitmasks like `0xC0` to the lower nibble.
- **Characteristics**: 
    - `GENERAL` (0210...): For heartbeats/status.
    - `CONTROL` (0a10...): For receiving bike button presses (Volume, Media, Call).
    - `MEDIA_INFO` (0610...): For song titles/artist metadata.

### 3. Volume Control Flow
1. Bike Button Press → Read by `BleService` → Processed in `Controls.kt`.
2. `Controls.kt` calculates the Android `AudioManager` step and sets system volume.
3. `Controls.kt` immediately calls `BleService.sendStatusUpdate()` to ACK the change back to the bike.
4. If this ACK is missing or slow, the bike will "snap-back" the volume to the previous level.

### 4. Known Constraints
- **MTU**: We request `256`, but the hardware might negotiate lower. All frame sizes must be checked.
- **Notification Access**: The `MediaSessionListener` and `NotificationService` require "Notification Access" permission in Android settings, not just standard runtime permissions.
- **GATT Jitter**: The bike's radio is sensitive to interference. If the queue stalls, the watchdog will reset the head of the queue after 3 seconds.

## 📂 Key Files to Watch
- `BleService.kt`: The "Engine" of the project. GATT logic, queues, and timer loops.
- `Controls.kt`: Logic for handling incoming bike events (Volume, Media, Calls).
- `CallFrame.kt`: Byte-level protocol definitions for every packet sent to the bike.
- `BleFeatures.kt`: Initialization and listener registration.

## 🛠 Debugging Tip
Look for `[QUEUE]` and `[BTCMD]` tags in Logcat. They show the exact flow of serialized operations and hex data being exchanged.
