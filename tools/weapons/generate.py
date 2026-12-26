"""Run with py -B tools/weapons/generate.py to rebuild the arsenal resources."""
import json
from pathlib import Path
from art import sprite

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / 'src/main/resources'
MOD = 'dyinglight2_execution'
ASSETS = RES / 'assets' / MOD
DATA = RES / 'data' / MOD
MATERIALS = {
    'wooden': ('木制', '#planks'),
    'stone': ('石制', '#stone_tool_materials'),
    'iron': ('铁制', 'iron_ingot'),
    'golden': ('金制', 'gold_ingot'),
    'diamond': ('钻石', 'diamond'),
    'netherite': ('下界合金', 'netherite_ingot'),
}

# M = tier ingredient, S = stick, L = leather. Spaces are empty slots.
KINDS = {
    'knife': ('小刀', 'Knife', 'small', [' M', 'S ']),
    'knuckles': ('指虎', 'Knuckles', 'fist', ['MMM', 'L L']),
    'machete': ('砍刀', 'Machete', 'standard', [' MM', ' M ', 'S  ']),
    'club': ('短棍', 'Club', 'standard', [' M', ' M', 'S ']),
    'mace': ('权杖', 'Mace', 'standard', [' M ', 'MMM', ' S ']),
    'hammer': ('战锤', 'War Hammer', 'standard', ['MMM', 'MSM', ' S ']),
    'long_club': ('长棍', 'Long Club', 'long', [' MM', ' S ', 'S  ']),
    'longsword': ('长剑', 'Longsword', 'long', ['  M', ' MM', 'SL ']),
    'long_axe': ('长斧', 'Long Axe', 'long', [' MM', ' SM', 'S  ']),
    'greataxe': ('双手斧', 'Two-Handed Axe', 'heavy', ['MMM', 'MSM', 'LSL']),
    'great_mace': ('双手权杖', 'Two-Handed Mace', 'heavy', ['MMM', 'MLM', ' S ']),
}


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf8')


def transform(yaw, angle, x, y, z, scale):
    return {hand + 'hand': {'rotation': [0, yaw * sign, angle * sign],
                          'translation': [x, y, z], 'scale': [scale] * 3}
            for hand, sign in [('right', 1), ('left', -1)]}


def displays():
    for profile, first, third in [
        ('small', (-53, 28, -2.18, 3.5, -.65, .64), (-90, 55, 0, 3.3, .5, .69)),
        ('fist', (-24, 8, -1.71, 3.5, -.85, .49), (-62, 10, 0, 1.5, 1, .53)),
        ('standard', (-49, 30, -2.7, 3.98, -2.72, .69), (-90, 55, 0, 4, .5, .95)),
        ('long', (-56, 30, -2.8, 4.38, -2.51, .96), (-83, 55, 0, 5.7, .6, 1.31)),
        ('heavy', (-51, 31, -2.83, 4.12, -4.23, .88), (-83, 55, 0, 5.9, .6, 1.36)),
    ]:
        display = {view + '_' + hand: value
                   for view, pose in [('firstperson', first), ('thirdperson', third)]
                   for hand, value in transform(*pose).items()}
        write(ASSETS / f'models/item/handling/{profile}.json',
              {'parent': 'minecraft:item/handheld', 'display': display})


def make_recipe(name, kind, tier, material, pattern):
    result = {'item': f'{MOD}:{name}'}
    tag = material.startswith('#')
    item = 'minecraft:' + material.lstrip('#')
    if tier == 'netherite':
        recipe = {'type': 'minecraft:smithing_transform',
                  'template': {'item': 'minecraft:netherite_upgrade_smithing_template'},
                  'base': {'item': f'{MOD}:diamond_{kind}'},
                  'addition': {'item': item}, 'result': result}
        unlock = {'items': [recipe['base']['item']]}
    else:
        keys = {'M': {'tag' if tag else 'item': item},
                'S': {'item': 'minecraft:stick'}, 'L': {'item': 'minecraft:leather'}}
        recipe = {'type': 'minecraft:crafting_shaped', 'category': 'equipment',
                  'pattern': pattern, 'key': {k: v for k, v in keys.items() if k in ''.join(pattern)},
                  'result': result, 'show_notification': True}
        unlock = {'tag': item} if tag else {'items': [item]}
    write(DATA / f'recipes/{name}.json', recipe)
    acquisition = {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [unlock]}}
    known = {'trigger': 'minecraft:recipe_unlocked', 'conditions': {'recipe': result['item']}}
    write(DATA / f'advancements/recipes/combat/{name}.json', {
        'parent': 'minecraft:recipes/root', 'criteria': {'material': acquisition, 'known': known},
        'requirements': [['material', 'known']], 'rewards': {'recipes': [result['item']]},
        'sends_telemetry_event': False})


def generate():
    displays()
    folder = ASSETS / 'textures/item'
    folder.mkdir(parents=True, exist_ok=True)
    zh, en = [json.loads((ASSETS / f'lang/{lang}.json').read_text(encoding='utf8'))
              for lang in ('zh_cn', 'en_us')]
    zh[f'itemGroup.{MOD}.weapons'] = '处决武器'
    en[f'itemGroup.{MOD}.weapons'] = 'Execution Weapons'
    zh[f'{MOD}.two_handed'] = '双手武器 · 攻击和处决时需空出副手'
    en[f'{MOD}.two_handed'] = 'Two-handed · Empty your offhand to attack or execute'
    for kind, (label, title, profile, pattern) in KINDS.items():
        for tier, (prefix, ingredient) in MATERIALS.items():
            name = tier + '_' + kind
            zh[f'item.{MOD}.{name}'] = prefix + label
            en[f'item.{MOD}.{name}'] = tier.title() + ' ' + title
            sprite(kind, tier).save(folder / f'{name}.png')
            parent = f'{MOD}:item/handling/{profile}'
            write(ASSETS / f'models/item/{name}.json',
                  {'parent': parent, 'textures': {'layer0': f'{MOD}:item/{name}'}})
            make_recipe(name, kind, tier, ingredient, pattern)
    write(ASSETS / 'lang/zh_cn.json', zh)
    write(ASSETS / 'lang/en_us.json', en)


if __name__ == '__main__':
    generate()
