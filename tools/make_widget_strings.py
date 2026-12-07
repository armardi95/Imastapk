#!/usr/bin/env python3
"""Строки виджетов на языке пользователя (07.12.2026).

Каталог виджетов и превью Android берёт строки из ресурсов по языку системы, а не из настроек Imast.
Поэтому языки сопоставлены так же, как приложение выбирает язык при первом запуске (LANG в index.html):
ru, uk, be, kk, ky, hy, az, ka, uz, tg, tk → русский, всё остальное → английский.
Английский — в values/ (по умолчанию), русский — в values-ru/ и копиями в остальные папки.
Превью-картинка для Android 11 и старше: drawable-nodpi/widget_preview_*_{ru,en}.webp и XML-ссылки на них.

Запуск: python3 tools/make_widget_strings.py
"""
import os, html

RU_LANGS = ['ru', 'uk', 'be', 'kk', 'ky', 'hy', 'az', 'ka', 'uz', 'tg', 'tk']

S = {  # имя: (английский, русский)
    'w_progress_name': ('Imast · progress', 'Imast · прогресс'),
    'w_progress_desc': ('Habit tree, days without and streaks. For an hour in the morning and evening: the question of the day.',
                        'Дерево привычек, «Дни без» и серии. Утром и вечером на час — вопрос дня.'),
    'w_today_name': ('Imast · today', 'Imast · сегодня'),
    'w_today_desc': ("Today's habits: check off with one tap", 'Привычки на сегодня: отметка одним касанием'),
    'w_label': ('IMAST · PROGRESS', 'IMAST · ПРОГРЕСС'),
    'w_open_once': ('Open Imast to see your progress', 'Откройте Imast, чтобы увидеть прогресс'),
    'w_open_once_today': ("Open Imast to see today's habits", 'Откройте Imast, чтобы увидеть привычки'),
    'w_answer': ('Answer', 'Ответить'),
    'w_today': ('TODAY', 'СЕГОДНЯ'),
    'w_open_app': ('Open Imast', 'Открыть Imast'),
    # превью в каталоге виджетов (Android 12+): пример, а не данные человека
    'pv_tree_label': ('HABIT TREE', 'ДЕРЕВО ПРИВЫЧЕК'),
    'pv_tree_big': ('12.4 m', '12,4 м'),
    'pv_tree_sub': ('a one-storey house', 'как одноэтажный дом'),
    'pv_count': ('1 of 2', '1 из 2'),
    'pv_h1': ('Morning exercise', 'Зарядка'),
    'pv_h2': ('Read 10 pages', 'Прочитать 10 страниц'),
}

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'res')


def esc(s):
    return html.escape(s, quote=False).replace("'", "\\'").replace('"', '\\"')


def write(folder, idx, head):
    d = os.path.join(ROOT, folder)
    os.makedirs(d, exist_ok=True)
    lines = ['<?xml version="1.0" encoding="utf-8"?>', '<!-- ' + head + ' Создано tools/make_widget_strings.py, правки — там. -->', '<resources>']
    for k, v in S.items():
        lines.append('    <string name="%s">%s</string>' % (k, esc(v[idx])))
    lines.append('</resources>')
    open(os.path.join(d, 'strings.xml'), 'w', encoding='utf-8').write('\n'.join(lines) + '\n')


def alias(folder, lang):
    d = os.path.join(ROOT, folder)
    os.makedirs(d, exist_ok=True)
    for w in ('progress', 'today'):
        open(os.path.join(d, 'widget_preview_%s.xml' % w), 'w').write(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Превью виджета для Android 11 и старше. Создано tools/make_widget_strings.py. -->\n'
            '<bitmap xmlns:android="http://schemas.android.com/apk/res/android" android:src="@drawable/widget_preview_%s_%s" />\n' % (w, lang))


write('values', 0, 'Английский: язык по умолчанию.')
alias('drawable', 'en')
for l in RU_LANGS:
    write('values-' + l, 1, 'Русский: так же приложение выбирает язык для «%s».' % l)
    alias('drawable-' + l, 'ru')
# values-en больше не нужен: английский — по умолчанию
old = os.path.join(ROOT, 'values-en', 'strings.xml')
if os.path.exists(old):
    os.remove(old)
    os.rmdir(os.path.dirname(old))
print('ok')
