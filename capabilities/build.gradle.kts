// Gives the `:capabilities` parent project the standard `clean` task (the `base` plugin only adds clean/assemble/build).
// `:capabilities` is only the folder that groups the capability modules; it had no build file, so Android Studio's
// "Build > Clean Project" failed with "Cannot locate tasks that match ':capabilities:clean'". The modules inside are untouched.
plugins { base }
