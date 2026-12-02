# Keep receivers and services declared in the manifest (AGP does this by default).

# BazaarUpdater: its AIDL interfaces must keep their names to bind to Bazaar's services.
-keep class com.farsitel.bazaar.** { *; }
