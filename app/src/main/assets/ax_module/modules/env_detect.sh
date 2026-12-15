#!/system/bin/sh
# SpotUI f0xygen / AxManager Bridge - Non-Root & Privilege Environment Detector

spotui_detect_env() {
    SPOTUI_UID="$(id -u 2>/dev/null || echo 2000)"
    SPOTUI_SDK="$(getprop ro.build.version.sdk 2>/dev/null || echo 0)"
    SPOTUI_ABI="$(getprop ro.product.cpu.abi 2>/dev/null || uname -m 2>/dev/null || echo unknown)"

    if [ "$SPOTUI_UID" = "0" ]; then
        SPOTUI_PRIV="ROOT_UID_0"
    elif [ "$SPOTUI_UID" = "2000" ]; then
        SPOTUI_PRIV="SHELL_UID_2000_NON_ROOT"
    else
        SPOTUI_PRIV="USER_UID_${SPOTUI_UID}"
    fi

    if [ -n "$FOXYGEN" ] || [ -d "/data/user_de/0/com.foxygen.manager" ] || [ -d "/data/data/com.foxygen.manager" ]; then
        SPOTUI_MANAGER="fOxygen"
    elif [ -n "$AXERON" ] || [ -n "$AXERONDIR" ] || [ -d "/data/user_de/0/com.android.shell/axeron" ]; then
        SPOTUI_MANAGER="AxManager"
    elif [ -n "$KSU" ]; then
        SPOTUI_MANAGER="KernelSU"
    elif [ -n "$MAGISK_VER" ]; then
        SPOTUI_MANAGER="Magisk"
    else
        SPOTUI_MANAGER="ADB_SHELL"
    fi

    if command -v nc >/dev/null 2>&1; then
        SPOTUI_NC_BIN="nc"
    elif command -v toybox >/dev/null 2>&1; then
        SPOTUI_NC_BIN="toybox nc"
    elif command -v busybox >/dev/null 2>&1; then
        SPOTUI_NC_BIN="busybox nc"
    else
        SPOTUI_NC_BIN=""
    fi

    if [ -x "/system/bin/app_process64" ]; then
        SPOTUI_APP_PROCESS="/system/bin/app_process64"
    elif [ -x "/system/bin/app_process" ]; then
        SPOTUI_APP_PROCESS="/system/bin/app_process"
    else
        SPOTUI_APP_PROCESS="app_process"
    fi

    export SPOTUI_UID SPOTUI_SDK SPOTUI_ABI SPOTUI_PRIV SPOTUI_MANAGER SPOTUI_NC_BIN SPOTUI_APP_PROCESS
}

# Print summary if executed directly
case "$0" in
    *env_detect.sh)
        spotui_detect_env
        echo "manager=${SPOTUI_MANAGER} privilege=${SPOTUI_PRIV} uid=${SPOTUI_UID} sdk=${SPOTUI_SDK} abi=${SPOTUI_ABI} app_process=${SPOTUI_APP_PROCESS} nc=${SPOTUI_NC_BIN:-none}"
        ;;
esac
