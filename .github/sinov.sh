#!/bin/bash
# Emulyatorda dasturni foydalanuvchi kabi ishlatib ko'rish. Natijalar sinov-natija/ ga yoziladi.
OUT=sinov-natija
mkdir -p $OUT
PKG=uz.javoxx.tozalagich
log() { echo "$(date +%T) $*" | tee -a $OUT/jurnal.txt; }

ui() { # ekrandagi matnlarni yozib oladi
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  python3 - /tmp/ui.xml <<'PY'
import sys, re
x = open(sys.argv[1], encoding="utf-8").read()
for t in re.findall(r'text="([^"]+)"', x): print(t)
PY
}
dismiss_anr() { # emulyatorning o'z "isn't responding" oynasini yopish (bizning dasturga aloqasi yo'q)
  if ui | grep -q "isn't responding"; then
    if ui | grep -q "uz.javoxx\|Xotira Tozalagich isn't"; then log "BIZNING DASTUR JAVOB BERMAYAPTI (ANR)"; fi
    tap_raw "Wait" || tap_raw "Close app"; log "tizim ANR oynasi yopildi"; sleep 1
  fi
}
shot() { dismiss_anr; adb exec-out screencap -p > $OUT/$1.png; ui > $OUT/$1.txt; log "ekran: $1"; }
tap() { dismiss_anr; tap_raw "$1"; }
tap_raw() { # matni bo'yicha bosish
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  xy=$(python3 - /tmp/ui.xml "$1" <<'PY'
import sys, re
x = open(sys.argv[1], encoding="utf-8").read(); want = sys.argv[2]
for m in re.finditer(r'<node [^>]*>', x):
    n = m.group(0)
    t = re.search(r'text="([^"]*)"', n)
    if t and t.group(1).startswith(want):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups()
        b = list(map(int, b)); print((b[0]+b[2])//2, (b[1]+b[3])//2); break
PY
)
  if [ -z "$xy" ]; then log "TOPILMADI: $1"; return 1; fi
  adb shell input tap $xy; log "bosildi: $1 ($xy)"; sleep 2
}
wait_text() { # matn chiqishini kutadi
  for i in $(seq 1 $2); do dismiss_anr; ui | grep -q "$1" && { log "chiqdi: $1 (${i}x3s)"; return 0; }; sleep 3; done
  log "CHIQMADI: $1"; return 1
}

adb wait-for-device
adb shell settings put global hide_error_dialogs 1 || true
sleep 40  # emulyator to'liq tinchlansin
log "Sinov fayllarini yaratish"
adb shell 'mkdir -p "/sdcard/Download/Nagram/Saved Attachments" /sdcard/Movies "/sdcard/Telegram/Telegram Video" /sdcard/BoshPapka/Ichki /sdcard/DCIM/Camera /sdcard/Pictures/Screenshots'
adb shell 'dd if=/dev/zero of=/sdcard/Movies/katta_video.mp4 bs=1048576 count=150 2>/dev/null'
adb shell 'dd if=/dev/zero of=/sdcard/Download/eski_hujjat.pdf bs=1024 count=700 2>/dev/null; touch -t 202301010000 /sdcard/Download/eski_hujjat.pdf'
adb shell 'dd if=/dev/zero of=/sdcard/Download/ilova.apk bs=1024 count=3000 2>/dev/null'
adb shell 'dd if=/dev/zero of="/sdcard/Telegram/Telegram Video/klip.mp4" bs=1024 count=5000 2>/dev/null'
adb shell 'dd if=/dev/zero of=/sdcard/Pictures/Screenshots/Screenshot_1.png bs=1024 count=300 2>/dev/null'
adb shell 'cd "/sdcard/Download/Nagram/Saved Attachments" && for i in $(seq 1 6000); do echo $i > f$i.jpg; done'
adb shell 'for d in $(seq 1 300); do mkdir -p /sdcard/Kop/p$d; echo x > /sdcard/Kop/p$d/a.txt; done'
adb shell 'ls -l /sdcard/Download/eski_hujjat.pdf' >> $OUT/jurnal.txt

adb install -r XotiraTozalagich.apk >> $OUT/jurnal.txt 2>&1 || log "O'RNATISH XATOSI"
adb logcat -c

log "1) Ruxsatsiz ochish"
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4
shot 01-ruxsat-ekrani
tap "Sozlamalarni ochish"; sleep 3; shot 02-tizim-sozlamasi
adb shell input keyevent KEYCODE_BACK; sleep 1

log "2) Ruxsat berib qayta ochish"
adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4
shot 03-boshlash
tap "Skanerlashni boshlash"
sleep 2; shot 04-skan-jarayoni
wait_text "Ichki xotira" 100 || true
shot 05-natija
adb shell input swipe 540 1800 540 600 300; sleep 1; shot 06-natija-pastki

log "3) Bo'limlarni ochish"
tap "Videolar" && { shot 07-videolar; tap "Eskisi"; shot 08-videolar-eskisi; adb shell input keyevent KEYCODE_BACK; sleep 2; }
tap "6 oydan eski" && { shot 09-eski-fayllar; adb shell input keyevent KEYCODE_BACK; sleep 2; }
tap "12 oy"; shot 10-12-oy
adb shell input swipe 540 600 540 1800 300; sleep 1
tap "Telegram va WhatsApp" && { shot 11-telegram; adb shell input keyevent KEYCODE_BACK; sleep 2; }

log "4) To'xtatib ko'rsatish tugmasi"
tap "Qayta skanerlash"
sleep 1; tap "To'xtatib" ; sleep 3; shot 12-toxtatilgan

log "5) Ekranni burish (holat saqlanadimi)"
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1; sleep 3; shot 13-yotiq
adb shell settings put system user_rotation 0; sleep 2

adb logcat -d -b crash > $OUT/crash.txt 2>&1
adb logcat -d | grep -iE "FATAL|AndroidRuntime|$PKG" | tail -200 > $OUT/logcat.txt
if grep -q "FATAL EXCEPTION" $OUT/crash.txt; then log "DASTUR QULADI"; else log "Qulash yo'q"; fi
log "Sinov tugadi"
