"""Copies repo/index.json to dist/index.json, adding each app's versionCode."""
import json, pathlib

versions = {}
for line in pathlib.Path("build/versions.properties").read_text().splitlines():
    if "=" in line:
        k, v = line.split("=", 1)
        versions[k] = int(v)

catalog = json.loads(pathlib.Path("repo/index.json").read_text())
for app in catalog["apps"]:
    module = app["id"] if app["id"] in ("launcher", "terminal", "settings", "installer", "updater") else "tools/" + app["id"]
    app["version"] = versions.get(module, 1)
pathlib.Path("dist").mkdir(exist_ok=True)
pathlib.Path("dist/index.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n")
print(json.dumps({a["id"]: a["version"] for a in catalog["apps"]}))
