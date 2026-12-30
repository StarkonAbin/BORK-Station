"""Fails when BORK uses something newer than its oldest Android version. Needs javap's output of all classes."""
import re
import sys
import xml.etree.ElementTree as ET

versions, minimum = sys.argv[1], int(sys.argv[2])
# Newer calls that the code only reaches on phones that have them.
GUARDED = {("dev.bork.hub.Helper", "create")}


def number(since):
    return int(float(since.split(":")[-1].split(",")[0])) if since else 1


known = {}
for c in ET.parse(versions).getroot().iter("class"):
    own = number(c.get("since"))
    parents = [x.get("name") for x in c if x.tag in ("extends", "implements")]
    members = {x.get("name"): number(x.get("since")) if x.get("since") else own for x in c if x.tag in ("method", "field")}
    known[c.get("name")] = (own, parents, members)


def first(name, member):
    """The first Android version with this member, which can also come from a parent."""
    if name not in known:
        return 0
    own, parents, members = known[name]
    if member in members:
        return max(own, members[member])
    return min((v for v in (first(p, member) for p in parents) if v), default=0)


found, cls, method = set(), "", ""
for line in sys.stdin:
    if m := re.match(r"\S.*\b(?:class|interface|enum) ([\w.$]+)", line):
        cls = m.group(1)
    elif (m := re.match(r"  \S.*?([\w$<>]+)\(.*\).*;", line)) and "//" not in line:
        method = m.group(1)
    elif m := re.search(r'// (?:Interface)?(Method|Field) ([\w/$]+)\."?([\w$<>]+)"?:(\S+)', line):
        kind, owner, name, signature = m.groups()
        since = max(first(owner, name + signature if kind == "Method" else name), known.get(owner, (0,))[0])
        if since > minimum and (cls, method) not in GUARDED:
            found.add(f"{cls}.{method} uses {owner}.{name}, which needs Android API {since}")
if found:
    sys.exit("\n".join(sorted(found)))
print(f"ok  nothing newer than Android API {minimum}")
