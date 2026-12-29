# CalmBuds release R8 rules
-keepattributes *Annotation*

# Keep our Parcelable / data / Android components cleanly
-keep class com.example.calmbuds.bluetooth.HeadsetConnectReceiver { *; }
-keep class com.example.calmbuds.service.HeadsetPopupListenerService { *; }
-keep class com.example.calmbuds.service.CalmCompanionDeviceService { *; }
-keep class com.example.calmbuds.service.WearReminderActionReceiver { *; }
-keep class com.example.calmbuds.service.TaskReminderReceiver { *; }
