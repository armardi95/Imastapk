#!/usr/bin/env python3
"""Картинки для больших виджетов «Imast · прогресс» (07.12.2026): векторы, а не растровые картинки —
чётко на любом размере и ничего не весят в обновлении виджета.

- widget_tree_1..5.xml — дерево привычек по ступеням роста рядом с человеком (1,7 м) для масштаба:
  1 росток (< 0,5 м), 2 саженец (до 1,7 м), 3 молодое дерево (до 6 м), 4 дерево (до 15 м), 5 большое дерево (от 15 м).
  Чем выше дерево, тем меньше рядом человек — рост виден сразу.
- widget_laurel.xml — веха: звезда в лавровом венке.

Запуск: python3 tools/make_widget_art.py
"""
import math, os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'res', 'drawable')
C_MAIN, C_LEFT, C_RIGHT, C_TRUNK, C_GROUND, C_PERSON, GOLD = '#4E8A5C', '#5FA06D', '#3F7A4D', '#8A6A3A', '#5C4B23', '#B8B0A0', '#D4AE5A'


def f(x):
    return ('%.2f' % x).rstrip('0').rstrip('.')


def circle(cx, cy, r):
    return 'M%s,%sa%s,%s 0,1 1,%s,0a%s,%s 0,1 1,%s,0z' % (f(cx - r), f(cy), f(r), f(r), f(2 * r), f(r), f(r), f(-2 * r))


def vec(name, w, h, vw, vh, paths, comment):
    body = '\n'.join('    <path %s />' % p for p in paths)
    open(os.path.join(OUT, name + '.xml'), 'w').write(
        '<?xml version="1.0" encoding="utf-8"?>\n<!-- %s Создано tools/make_widget_art.py. -->\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="%ddp" android:height="%ddp"\n    android:viewportWidth="%d" android:viewportHeight="%d">\n%s\n</vector>\n'
        % (comment, w, h, vw, vh, body))


def fill(color, d, alpha=None):
    return 'android:fillColor="%s"%s android:pathData="%s"' % (color, ' android:fillAlpha="%s"' % alpha if alpha else '', d)


def stroke(color, width, d):
    return 'android:strokeColor="%s" android:strokeWidth="%s" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="%s"' % (color, f(width), d)


GROUND = 150


def person(x, scale):
    hp = 1.7 * scale
    r = hp * 0.07
    top = GROUND - hp
    sw = max(1.0, scale * 0.06)
    d = 'M%s,%sV%s M%s,%sL%s,%s M%s,%sL%s,%s M%s,%sL%s,%s M%s,%sL%s,%s' % (
        f(x), f(top + 2 * r), f(GROUND - hp * 0.45),
        f(x), f(GROUND - hp * 0.75), f(x - hp * 0.16), f(GROUND - hp * 0.5),
        f(x), f(GROUND - hp * 0.75), f(x + hp * 0.16), f(GROUND - hp * 0.5),
        f(x), f(GROUND - hp * 0.45), f(x - hp * 0.14), f(GROUND),
        f(x), f(GROUND - hp * 0.45), f(x + hp * 0.14), f(GROUND))
    return [stroke(C_PERSON, sw, d), stroke(C_PERSON, sw, circle(x, top + r, r))]


def tree(cx, t, stage):
    """Дерево высотой t (единицы холста) с основанием на земле; чем выше ступень, тем пышнее крона"""
    r = t * (0.27 if stage >= 4 else 0.3)
    tw = max(2.0, t * 0.06)
    cy = GROUND - t + r
    out = [fill(C_TRUNK, 'M%s,%sh%sV%sh%sz' % (f(cx - tw / 2), f(GROUND), f(tw), f(cy + r * 0.4), f(-tw)))]
    if stage >= 4:  # ветви
        bw = max(1.5, tw * 0.45)
        out.append(stroke(C_TRUNK, bw, 'M%s,%sL%s,%s M%s,%sL%s,%s' % (f(cx), f(cy + r * 1.6), f(cx - r * 1.1), f(cy + r * 1.05),
                                                                         f(cx), f(cy + r * 1.4), f(cx + r * 1.1), f(cy + r * 0.95))))
    if stage >= 5:  # нижний ярус кроны
        out.append(fill(C_RIGHT, circle(cx - r * 1.25, cy + r * 1.0, r * 0.55)))
        out.append(fill(C_LEFT, circle(cx + r * 1.25, cy + r * 1.0, r * 0.55)))
    out.append(fill(C_MAIN, circle(cx, cy, r)))
    if stage >= 4:
        out.append(fill(C_LEFT, circle(cx - r * 0.55, cy - r * 0.35, r * 0.55)))
        out.append(fill(C_RIGHT, circle(cx + r * 0.6, cy - r * 0.3, r * 0.5)))
    out.append(fill(C_LEFT, circle(cx - r * 0.72, cy + r * 0.45, r * 0.66)))
    out.append(fill(C_RIGHT, circle(cx + r * 0.72, cy + r * 0.45, r * 0.66)))
    return out


def sprout(cx, t):
    stem = stroke(C_RIGHT, max(1.5, t * 0.08), 'M%s,%sV%s' % (f(cx), f(GROUND), f(GROUND - t * 0.7)))
    top = GROUND - t * 0.7
    leaf = lambda s: fill(C_LEFT if s < 0 else C_MAIN, 'M%s,%sQ%s,%s %s,%sQ%s,%s %s,%sz' % (
        f(cx), f(top), f(cx + s * t * 0.25), f(top - t * 0.45), f(cx + s * t * 0.55), f(top - t * 0.3),
        f(cx + s * t * 0.35), f(top + t * 0.05), f(cx), f(top)))
    return [stem, leaf(-1), leaf(1)]


def ground():
    return [stroke(C_GROUND, 2, 'M8,%sH232' % GROUND)]


# ступень: (масштаб — единиц холста на метр, высота дерева в метрах, комментарий)
STAGES = [(60, 0.35, 'росток'), (60, 1.25, 'саженец'), (30, 4.0, 'молодое дерево'), (13, 10.0, 'дерево'), (5.3, 25.0, 'большое дерево')]
for i, (sc, m, name) in enumerate(STAGES, 1):
    t = m * sc
    parts = ground() + person(52, sc) + (sprout(150, t) if i == 1 else tree(150, t, i))
    vec('widget_tree_%d' % i, 240, 160, 240, 160, parts, 'Дерево привычек, ступень %d: %s (%s м), рядом человек 1,7 м.' % (i, name, ('%g' % m).replace('.', ',')))

# лавровый венок со звездой
parts = []
cx, cy, R = 100, 104, 70
for s in (-1, 1):
    # ветка: дуга снизу вверх
    a0, a1 = math.radians(100), math.radians(225)
    pts = []
    for k in range(9):
        a = a0 + (a1 - a0) * k / 8
        x = cx + s * R * math.cos(a) * -1 if False else cx - s * R * math.cos(a)
        y = cy - R * math.sin(a) * -1
        pts.append((x, y, a))
    stem = 'M%s,%s' % (f(pts[0][0]), f(pts[0][1])) + ''.join('L%s,%s' % (f(x), f(y)) for x, y, _ in pts[1:])
    parts.append(stroke(GOLD, 2.2, stem))
    for k, (x, y, a) in enumerate(pts[1:], 1):
        # лист наружу и вдоль ветки
        tang = a + math.pi / 2
        for side in (-1, 1):
            ang = tang + side * 0.9
            L = 15 - k * 0.6
            tx, ty = x - s * L * math.cos(ang), y + L * math.sin(ang)
            nx, ny = (ty - y) * 0.35, -(tx - x) * 0.35
            mx, my = (x + tx) / 2, (y + ty) / 2
            parts.append(fill(GOLD, 'M%s,%sQ%s,%s %s,%sQ%s,%s %s,%sz' % (f(x), f(y), f(mx + nx), f(my + ny), f(tx), f(ty), f(mx - nx), f(my - ny), f(x), f(y)), '0.85'))
star = []
for k in range(10):
    a = -math.pi / 2 + k * math.pi / 5
    r = 34 if k % 2 == 0 else 14
    star.append((cx + r * math.cos(a), cy - 4 + r * math.sin(a)))
parts.append(fill(GOLD, 'M' + 'L'.join('%s,%s' % (f(x), f(y)) for x, y in star) + 'z'))
vec('widget_laurel', 200, 200, 200, 200, parts, 'Веха: звезда в лавровом венке.')

# ночное небо за картинкой большого виджета: тусклые звёзды, пояс Ориона и Сириус (образ из презентации Imast)
import random
rnd = random.Random(7)
parts = []
for _ in range(34):
    x, y = rnd.uniform(6, 294), rnd.uniform(6, 294)
    r = rnd.choice([0.7, 0.8, 0.9, 1.0, 1.2, 1.4])
    parts.append(fill(rnd.choice(['#EDE6D6', '#EDE6D6', GOLD]), circle(x, y, r), '%.2f' % rnd.uniform(0.18, 0.5)))
for (x, y) in [(176, 70), (190, 64), (204, 58)]:  # пояс Ориона
    parts.append(fill('#EDE6D6', circle(x, y, 1.9), '0.75'))
parts.append(fill(GOLD, circle(128, 104, 7), '0.10'))  # Сириус — ярче остальных, по линии пояса вниз-влево
parts.append(fill('#EDE6D6', circle(128, 104, 2.8), '0.9'))
vec('widget_sky', 300, 300, 300, 300, parts, 'Ночное небо за картинкой большого виджета: звёзды, пояс Ориона и Сириус.')
print('ok')
