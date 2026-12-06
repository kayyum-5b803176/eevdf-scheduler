// Gives the build-logic root project the standard `clean` task (the `base` plugin only adds clean/assemble/build).
// Android Studio runs "Build > Clean Project" on every included build and failed with
// "Cannot locate tasks that match ':build-logic:clean'" because this root project had no build file.
// The :convention plugin project is untouched.
plugins { base }
