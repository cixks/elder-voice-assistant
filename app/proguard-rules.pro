# Amap SDK uses reflection/JNI for part of its navigation, location, search,
# and map APIs. Keep vendor entry points stable; R8 can still shrink app code
# and Android resources that are not referenced.
-keep class com.amap.api.** { *; }
-keep class com.autonavi.** { *; }
