[app]

title = JARVIS
package.name = jarvis
package.domain = org.sameer
source.dir = .
source.include_exts = py,png,jpg,kv
version = 1.0

requirements = python3,kivy,requests

orientation = portrait
fullscreen = 0

android.permissions = INTERNET,RECORD_AUDIO

android.api = 35
android.sdk_path = /home/runner/.android/sdk
android.minapi = 23
android.archs = arm64-v8a
android.accept_sdk_license = True
android.skip_update = True
[buildozer]

log_level = 2
warn_on_root = 1
