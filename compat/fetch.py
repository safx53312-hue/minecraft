"""Download a reference mod's Minecraft 1.21.1 Fabric build from Modrinth, if it has one."""
import hashlib, json, os, sys, urllib.parse, urllib.request

def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "stagecraft-compat-check"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()

names = sys.argv[1].split(",")          # exact project slugs to try
for slug in names:
    try:
        url = ("https://api.modrinth.com/v2/project/%s/version?" % slug) + urllib.parse.urlencode(
            {"game_versions": '["1.21.1"]', "loaders": '["fabric"]'})
        versions = json.loads(get(url))
    except Exception as e:
        print("COMPAT", slug, "not on Modrinth:", e)
        continue
    if not versions:
        print("COMPAT", slug, "has no 1.21.1 Fabric build")
        continue
    f = next((f for f in versions[0]["files"] if f.get("primary")), versions[0]["files"][0])
    data = get(f["url"])
    os.makedirs("build/compat", exist_ok=True)
    open(os.path.join("build/compat", slug + ".jar"), "wb").write(data)
    print("COMPAT found", slug, versions[0]["version_number"], f["filename"], "sha1", hashlib.sha1(data).hexdigest())
    break
