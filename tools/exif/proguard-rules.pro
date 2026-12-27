# metadata-extractor creates its EXIF directories by reflection (Class.newInstance), which R8 can't
# see: without this it removes their constructors and no photo shows its EXIF or GPS.
-keep class * extends com.drew.metadata.Directory { <init>(); }
