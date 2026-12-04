# RouteForge Rider 1.14

Rider 1.14 adds a live offer alert for available deliveries. When the rider is on duty, has an enabled GPS fix, and has no active assignment, a newly available offer produces a high-importance Android notification with vibration and a countdown tied to the server's claim deadline.

The new offer-alert channel loops the rider-selected notification sound while the offer remains live. The loop stops when the offer is withdrawn or expires, duty is paused, or the rider receives an active assignment. Account includes a seven-second delivery-alert test so the rider can check sound and notification settings without going on duty.

The notification uses a private lock-screen visibility setting and a generic public preview. The actual offer details are shown after the rider opens the app. Android remains responsible for notification permission, channel sound/importance, volume, heads-up display and Do Not Disturb. RouteForge does not bypass Do Not Disturb or force the phone display to wake.

Install Rider 1.14 over the existing signed RouteForge Rider app. It retains the same package ID and original owner signing certificate. Do not uninstall or clear app storage. Existing rider accounts, saved GPS, delivery reports and offline queues remain on the device. After installation, open Account and use **Play delivery alert test**, then confirm notification permission and the New delivery offers channel are enabled.

The offer countdown is the server's existing 30-second claim window. A phone must have a network connection and its on-duty location service active to receive new offers promptly. Real-phone speaker, sleep-state and background delivery still require a field check; the Android 15 emulator suite verifies the alert channel, notification privacy, vibration, countdown and stop conditions.
