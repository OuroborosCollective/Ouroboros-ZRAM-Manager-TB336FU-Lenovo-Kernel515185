#!/system/bin/sh
# Read-only diagnostic for one TB336FU. Run through adb shell or Shizuku/rish.
# No su, no settings changes, no writes. No paths from the command line.
PATH=/system/bin:/system/xbin
export PATH
set -f
printf '%s\n' 'OZM 1.0 / read only'
model=$(getprop ro.product.model) || exit 2
sdk=$(getprop ro.build.version.sdk) || exit 2
[ "$model" = TB336FU ] && [ "$sdk" = 36 ] || {
    echo 'Wrong model, API or unavailable identity'
    exit 2
}
uid=$(id -u) || exit 2
printf 'model=%s sdk=%s uid=%s\n' "$model" "$sdk" "$uid"
[ "$uid" = 2000 ] || { echo 'ADB shell UID required'; exit 2; }
partial=0
id -Z || partial=1
grep -E '^(Uid|CapEff|Seccomp|NoNewPrivs):' /proc/$$/status || partial=1
for key in ro.build.display.id ro.build.type ro.debuggable ro.secure \
    mmd.enabled_aconfig persist.sys.zram_wb_enabled \
    persist.sys.zram_wb_list persist.sys.zram_wb_size
do
    value=$(getprop "$key") || partial=1
    [ -n "$value" ] || { value=UNKNOWN; partial=1; }
    printf '%s=%s\n' "$key" "$value"
done
printf 'zram_enabled='
settings get global zram_enabled || partial=1
grep -E '^(MemTotal|MemAvailable|SwapTotal|SwapFree):' /proc/meminfo || partial=1
printf '%s\n' 'Swap rows (redacted): type sizeKiB usedKiB priority'
if rows=$(cat /proc/swaps); then
    printf '%s\n' "$rows" | while read -r path kind size used pri; do
        case "$path" in
            Filename) continue ;;
            /dev/block/zram[0-9]*|/dev/zram[0-9]*) label=zram ;;
            *) label=other ;;
        esac
        printf '%s %s %s %s %s\n' "$label" "$kind" "$size" "$used" "$pri"
    done
else
    partial=1
fi
for field in disksize mm_stat bd_stat; do
    printf '%s=' "$field"
    cat /sys/block/zram0/"$field" || { echo UNKNOWN; partial=1; }
done
device=$(cat /sys/block/zram0/backing_dev) || partial=1
case "$device" in
    /dev/*) echo 'backing_dev=DEVICE_REPORTED_PATH_REDACTED' ;;
    none|'(none)') echo 'backing_dev=NONE_REPORTED' ;;
    *) echo 'backing_dev=UNKNOWN'; partial=1 ;;
esac
cat /proc/pressure/memory || partial=1
echo 'swapAction=UNVERIFIED writes=false'
[ "$partial" = 0 ] || exit 3
exit 0
