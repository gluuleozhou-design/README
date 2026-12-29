"""Smaller items in the hand and on the ground. Hotbar and inventory icons are left alone."""
import copy

HELD, THIRD, GROUND = 0.56, 0.8, 0.65


def _scaled(t, k, drop=0.0):
    t = copy.deepcopy(t)
    t["scale"] = [round(x * k, 4) for x in t.get("scale", [1, 1, 1])]
    if drop:
        tr = t.get("translation", [0, 0, 0])
        t["translation"] = [tr[0], round(tr[1] - drop, 3), tr[2]]
    return t


def shrink(display, drop):
    out = {}
    for ctx, t in display.items():
        if ctx.startswith("firstperson"):
            out[ctx] = _scaled(t, HELD, drop)
        elif ctx.startswith("thirdperson"):
            out[ctx] = _scaled(t, THIRD)
        elif ctx == "ground":
            out[ctx] = _scaled(t, GROUND)
        else:
            out[ctx] = t
    return out


def build(v):
    out = {}
    for n in v.names("models/"):
        if "firstperson" not in v.read(n).decode():
            continue
        m = v.json(n)
        m["display"] = shrink(m["display"], 1.1 if n.startswith("models/item/") else 0.5)
        out[n] = m
    hand = {"rotation": [0, -90, 25], "translation": [1.13, 1.7, 1.13], "scale": [0.27, 0.27, 0.27]}
    left = {**hand, "rotation": [0, 90, -25]}
    out["models/item/totem_of_undying.json"] = {
        "parent": "minecraft:item/generated",
        "textures": {"layer0": "minecraft:item/totem_of_undying"},
        "display": {
            "firstperson_righthand": hand,
            "firstperson_lefthand": left,
            "thirdperson_righthand": {"translation": [0, 2.5, 1], "scale": [0.36, 0.36, 0.36]},
            "ground": {"translation": [0, 2, 0], "scale": [0.28, 0.28, 0.28]},
            # The pop animation draws the item with this one
            "fixed": {"rotation": [0, 180, 0], "scale": [0.16, 0.16, 0.16]},
        },
    }
    return out
