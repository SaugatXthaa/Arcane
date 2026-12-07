#!/usr/bin/env python3
"""Add ARCANE's new iOS Swift sources to the Capacitor Xcode project."""
import re
import uuid

PBX = "/home/z/my-project/anime-app/ios/App/App.xcodeproj/project.pbxproj"

FILES = [
    "MangaReaderPlugin.swift",
    "MangaImageCache.swift",
    "NativeMangaCurlController.swift",
    "MangaPageViewController.swift",
    "MangaReaderHostController.swift",
    "ViewController.swift",
]

with open(PBX) as f:
    text = f.read()

if "MangaReaderPlugin.swift" in text:
    print("pbxproj already patched")
    raise SystemExit(0)

build_ids, ref_ids = [], []
for name in FILES:
    bid = uuid.uuid4().hex[:24].upper()
    rid = uuid.uuid4().hex[:24].upper()
    build_ids.append((name, bid))
    ref_ids.append((name, rid))

# 1. PBXBuildFile section
bm = "/* Begin PBXBuildFile section */"
entries = "".join(
    f'\t\t{bid} /* {name} in Sources */ = {{isa = PBXBuildFile; fileRef = {rid} /* {name} */; }};\n'
    for name, bid, rid in [(n, b, r) for (n, b), (_, r) in zip(build_ids, ref_ids)]
)
text = text.replace(bm, bm + "\n" + entries.rstrip("\n"), 1)

# 2. PBXFileReference section
fm = "/* Begin PBXFileReference section */"
fentries = "".join(
    f'\t\t{rid} /* {name} */ = {{isa = PBXFileReference; lastKnownFileType = sourcecode.swift; path = {name}; sourceTree = "<group>"; }};\n'
    for (name, rid) in ref_ids
)
text = text.replace(fm, fm + "\n" + fentries.rstrip("\n"), 1)

# 3. App group children (anchor: AppDelegate.swift file ref line)
anchor = "504EC3071FED79650016851F /* AppDelegate.swift */,"
children = "".join(
    f"\n\t\t\t\t{rid} /* {name} */," for (name, rid) in ref_ids
)
text = text.replace(anchor, anchor + children, 1)

# 4. Sources build phase (anchor: AppDelegate build line)
src_anchor = "504EC3081FED79650016851F /* AppDelegate.swift in Sources */,"
srcs = "".join(
    f"\n\t\t\t\t{bid} /* {name} in Sources */," for (name, bid) in build_ids
)
text = text.replace(src_anchor, src_anchor + srcs, 1)

with open(PBX, "w") as f:
    f.write(text)

print("patched pbxproj with", len(FILES), "swift files")
for (name, bid), (_, rid) in zip(build_ids, ref_ids):
    print(f"  {name}: build {bid} ref {rid}")
