"""profile.py build/outputs/apk/release out.dm

Takes the profile AGP made beside the APK for the newest Android versions, the minimum one of the app among them, and
names the package and the version in it, as Google Play's do. Android pairs it with the APK of the same name.
"""
import json
import os
import sys
import zipfile

outputs, out = sys.argv[1:]
metadata = json.load(open(os.path.join(outputs, "output-metadata.json")))
newest = max(metadata["baselineProfiles"], key=lambda it: it["maxApi"])
if newest["minApi"] > metadata.get("minSdkVersionForDexing", newest["minApi"]):
    sys.exit(f"No profile for the oldest Android of the app: {metadata['baselineProfiles']}")
(source,) = newest["baselineProfiles"]
(element,) = metadata["elements"]
manifest = dict(packageName=metadata["applicationId"], versionCode=element["versionCode"])
with zipfile.ZipFile(os.path.join(outputs, source)) as profile, zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as target:
    names = profile.namelist()
    if not {"primary.prof", "primary.profm"} <= set(names):
        sys.exit(f"Not a profile: {names}")
    for name in names:
        target.writestr(name, profile.read(name))
    target.writestr("manifest.json", json.dumps(manifest))
