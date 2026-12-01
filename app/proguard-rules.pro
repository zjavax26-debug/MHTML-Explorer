# R8 performs code shrinking, optimization and name obfuscation for Release builds.
# Keep only attributes that may be useful for runtime annotations and Kotlin reflection.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
