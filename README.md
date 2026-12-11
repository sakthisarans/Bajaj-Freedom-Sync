# Bajaj Freedom BLE Bridge

A high-performance Android application designed to bridge the gap between your smartphone and the Bajaj Freedom instrument cluster via Bluetooth Low Energy (BLE). This project enables smart features like Turn-by-Turn navigation, media synchronization, call/SMS alerts, and ride analytics directly on your bike's display.

## 🚀 Key Features

### 1. BLE Connectivity & Synchronization
- **Robust Serialized Queue**: Enforces strict order of GATT operations with configurable inter-packet delays (80ms) to ensure stability on fragile bike hardware.
- **Bi-directional Volume Sync**: Real-time volume synchronization between Android system streams and the bike's hardware buttons.
- **Heartbeat System**: Periodic status frames keep the cluster updated with phone battery, signal strength, and call state.

### 2. Media & Notifications
- **Media Metadata**: Displays Song Title, Artist, and Album with progress tracking on the cluster.
- **Call Alerts**: Real-time Caller ID for incoming and active calls.
- **Smart SMS/WhatsApp Alerts**: Message alerts can be limited to contacts selected by the user.
- **Notification Access**: Uses Android Notification Listener Service for seamless background operation.

### 3. Navigation (TBT)
- **Turn-by-Turn Integration**: Parses Google Maps notifications to send maneuver icons and distances to the cluster.
- **Dynamic Distance Scaling**: Automatically converts and scales distances for the bike's display format.

### 4. Ride Analytics
- **GPS Ride Tracking**: Logs distance, speed, and duration using the phone's location.
- **Battery Guard**: Monitors phone battery and alerts the rider when levels are low.
- **Analytics Dashboard**: In-app visualization of ride history and performance.

### 5. Service & Configuration
- **Service Reminders**: Record the last service date and odometer reading, then track service reminders.
- **Configuration Transfer**: Export and import supported app settings and service details as a JSON file.
- **About**: App information is available from Settings.

## 📊 Data Availability
Ride distance and speed in analytics are calculated from the phone's GPS; the battery status sent to the cluster is the phone's battery level. Inspection of the Ride Connect 1.11.87 decompiled app shows BLE control events for cluster inputs and app-to-cluster data for features such as navigation, media, and alerts. It does not show a supported feed for vehicle speed, odometer, fuel level, gear, or engine telemetry. The separate TFT/Wi-Fi path handles display and touch interaction, not confirmed vehicle sensor data. Service odometer readings are therefore user-entered, not read from the bike.

## 🛠 Tech Stack
- **Language**: Kotlin
- **Architecture**: Service-based background processing
- **Communication**: Bluetooth Low Energy (BLE) / GATT
- **Libraries**: 
    - Timber (Logging)
    - Google Play Services (Location/Maps)
    - Android Jetpack (UI & Lifecycle)

## 🔧 Installation & Setup
1. Clone the repository.
2. Open in Android Studio.
3. Build and install on an Android device (Physical device required for BLE).
4. Grant **Notification Access** and **Nearby Devices** (Bluetooth) permissions.
5. Pair with "Bajaj Freedom" cluster.

## ⚠️ Stability Notes
The Bajaj Freedom cluster uses a very limited Bluetooth buffer. This app implements a custom **Serialized GATT Manager** in `BleService.kt` to prevent packet collisions and write failures. Modification of the `80ms` delay or the `26-byte` packet size in `CallFrame.kt` is not recommended without extensive testing.

---
Developed for the Bajaj Freedom Community.
