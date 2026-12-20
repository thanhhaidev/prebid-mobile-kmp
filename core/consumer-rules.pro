# Play Services advertising id is looked up by reflection so the dependency stays optional.
-keep class com.google.android.gms.ads.identifier.AdvertisingIdClient { *; }
-keep class com.google.android.gms.ads.identifier.AdvertisingIdClient$Info { *; }
-dontwarn com.google.android.gms.ads.identifier.**

# Open Measurement SDK (packed in the AAR): keep its API as the OM JS service and verification scripts expect it.
-keep class com.iab.omid.library.prebidorg.** { *; }
