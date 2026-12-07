#!/bin/bash
# Проверка виджетов Imast на эмуляторе (workflow «Widget check», 07.12.2026). Скриншоты — в $OUT.
# 1) виджет, поставленный в APK 1.20, остаётся на месте после обновления;
# 2) все карточки «Прогресса» и «Сегодня» на шрифте 100/130/150%, ширина экрана 360 dp, RU и EN;
# 3) превью из каталога виджетов; 4) отметка одним касанием в «Сегодня».
set -u
OUT=${OUT:-out}; mkdir -p "$OUT"
NEW=${NEW:-app/build/outputs/apk/widgetcheck/app-widgetcheck.apk}
OLD=${OLD:-old/imast.apk}
HOSTAPK=${HOSTAPK:-tools/widgethost/app/build/outputs/apk/debug/app-debug.apk}
shot() { sleep "${2:-2}"; adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1; sleep 0.3; adb exec-out screencap -p > "$OUT/$1.png"; }
host() { adb shell am start -W -n app.imast.widgethost/.HostActivity --es mode "$1" --es title "'$2'" ${3:+--es lang $3} ${SET:+--es set $SET} > /dev/null; }
sc() { adb shell am start -n app.imast.demo/app.imast.WidgetCheckActivity --es sc "$1" --es lang "$2" > /dev/null; sleep 2; }

adb wait-for-device
adb shell wm size 1236x2640   # 412 × 880 dp
adb shell wm density 480
adb shell settings put system font_scale 1.0
# системные окна «приложение не отвечает» (бывает у лаунчера эмулятора) не должны закрывать скриншоты
adb shell settings put global hide_error_dialogs 1
adb logcat -c

echo "== 1. обновление 1.20 → 1.21"
adb install -r "$OLD"
adb install -r "$HOSTAPK"
adb shell appwidget grantbind --package app.imast.widgethost --user 0 || adb shell cmd appwidget grantbind --package app.imast.widgethost --user 0
host bind "APK 1.20 до обновления"; shot 00_old_1.20 5
adb install -r "$NEW"
sleep 4
host render "после обновления на 1.21, Imast ещё не открывали"; shot 01_upgraded 5
host bindtoday "виджет «Сегодня» добавлен"; shot 02_today_added 4

echo "== 2. карточки × шрифт × язык"
# QUICK=1 (старый Android, медленный эмулятор): только 100% и 150%, русский, основные карточки
FONTS="1.0 1.3 1.5"; LANGS="ru en"; EN_FONTS="1.0 1.5"; SCEN="tree ab abslip streak veha record question hidden nodata nohabits"
if [ "${QUICK:-0}" = 1 ]; then FONTS="1.0 1.5"; LANGS="ru"; SCEN="tree ab streak record question"; fi
for fs in $FONTS; do
  adb shell settings put system font_scale $fs; sleep 2
  for lang in $LANGS; do
    if [ "$lang" = en ] && ! echo " ${EN_FONTS:-$FONTS} " | grep -q " $fs "; then continue; fi
    for s in $SCEN; do
      sc $s $lang
      for SET in a b c d; do host render "$s $lang $fs · $SET"; shot "s_${fs}_${lang}_${s}_${SET}" 2; done
      SET=
    done
    host preview "превью $lang $fs" $lang; shot "p_${fs}_${lang}" 3
  done
done
adb shell settings put system font_scale 1.0; sleep 2

echo "== 3. касание по строке «Сегодня»"
sc tree ru
SET=b host render "до касания"; shot t1_before 3
adb shell uiautomator dump /sdcard/ui.xml > /dev/null && adb pull /sdcard/ui.xml "$OUT/ui.xml" > /dev/null
B=$(tr '>' '\n' < "$OUT/ui.xml" | grep 'text="Чтение"' | grep -o 'bounds="[^"]*"' | head -1 | tr -dc '0-9,[]' | tr '[],' '   ')
set -- $B
if [ $# -ge 4 ]; then
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  sleep 3
  SET=b host render "после касания по «Чтение»"; shot t2_after 3
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  sleep 3
  SET=b host render "второе касание снимает отметку"; shot t3_undo 3
else
  echo "строка «Чтение» не найдена"
fi
adb logcat -d -s WIDGETCHECK:* AndroidRuntime:E > "$OUT/logcat.txt"
grep -c LOST "$OUT/logcat.txt" || true
