# What's fixed
### [In-App](https://github.com/emartech/android-emarsys-sdk/wiki#3-inapp)
* Fixed an issue which could cause an IllegalStateException when an In-App message was dismissed after the host activity saved its state
* Fixed an issue where an In-App message could get stuck when it was closed before it was displayed
* Improved In-App message presentation by committing the dialog asynchronously

### [Inline In-App](https://github.com/emartech/android-emarsys-sdk/wiki#32-inline-in-app)
* Fixed an issue which could cause a crash when an InlineInAppView was used before the SDK setup was completed. The WebView is now created only when it is needed

### [Push](https://github.com/emartech/android-emarsys-sdk/wiki#2-push)
* Fixed an issue which could cause the push token to be stored on the main thread

### [Emarsys SDK](https://github.com/emartech/android-emarsys-sdk/wiki)
* Fixed an issue which could cause a crash after a backup restore, due to an UnrecoverableKeyException during encrypted shared preferences handling
* Fixed an issue which could cause a crash when the encryption key used for encrypted shared preferences was invalid or unavailable
* Fixed an issue where custom events could fail to merge into a single request in the offline queue
* Improved performance by no longer loading the whole offline queue when the network connection is restored
* Fixed an issue which could cause ANR errors by registering the network callback on a background thread* 

# What's changed
### [Emarsys SDK](https://github.com/emartech/android-emarsys-sdk/wiki)
* Updated the Kotlin version used by the SDK from 2.2.21 to 2.4.21. Apps using the SDK with an older Kotlin version might need to update their Kotlin version
* Updated dependency versions and resolved security vulnerabilities
* Converted the remaining internal Java classes to Kotlin
