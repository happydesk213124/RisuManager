set -eu
umask 077
if [[ $1 == ac-token && $2 == ArchiveCenter2@local ]]; then
    LD_PRELOAD= LD_LIBRARY_PATH= CLASSPATH="$3" /system/bin/app_process /system/bin com.termux.app.TokenBridge "$4"
    exit 0
fi
base="$HOME/.risu-manager/lite"
mkdir -p "$base"
live(){
    [[ -f $base/$1.pid ]] || return 1
    read -r pid stamp action < "$base/$1.pid" || return 1
    [[ $pid =~ ^[1-9][0-9]*$ && -r /proc/$pid/stat && $(cut -d' ' -f22 "/proc/$pid/stat") == "$stamp" ]]
}
if [[ $1 == status ]]; then
    shift
    printf 'OK\n'
    for id in "$@"; do
        [[ $id =~ ^[A-Za-z0-9_@][A-Za-z0-9_.@-]*$ ]] || exit 2
        dir="$HOME/$id"
        state="$HOME/.risu-manager/$id"
        version=-; branch=-; job=-
        if live "$id"; then job=$action; fi
        if [[ $id == @tailscale ]]; then
            if [[ -x $PREFIX/bin/tailscaled-start || -x $HOME/bin/tailscaled-start ]]; then version=installed; fi
        elif [[ $id == RisuPost || $id == ArchiveCenter2@local ]]; then
            if [[ -s $dir/current ]]; then version=$(head -c 60 "$dir/current"); fi
        elif [[ $id == Custom-* ]]; then version=custom
        elif [[ -f $dir/dist/index.html && -f $dir/server/node/server.cjs ]]; then
            version=$(head -c 60 "$state/version" 2>/dev/null || true)
            if [[ $version != *" "* ]]; then
                sha=$(git -C "$dir" rev-parse --short HEAD 2>/dev/null || true)
                num=$(sed -n 's/^ *"version" *: *"\([0-9.]*\)".*/\1/p' "$dir/package.json" 2>/dev/null | head -1)
                version="$sha $num"
            fi
            branch=$(git -C "$dir" symbolic-ref --short HEAD 2>/dev/null || true)
        fi
        echo "$id|$version|$job|$branch"
    done
    exit 0
fi
id=$2
[[ $id =~ ^[A-Za-z0-9_@][A-Za-z0-9_.@-]*$ ]] || exit 2
if [[ $1 == backups ]]; then
    for f in "$HOME/.risu-manager/$id/"*.tar; do
        [[ -f $f && ! -L $f ]] && echo "${f##*/}"
    done
    exit 0
fi
if [[ $1 == stop ]]; then
    if live "$id"; then
        if [[ $id == RisuPost && $action == run && $(cat "$HOME/RisuPost/current") == *-apk ]]; then
            touch "$base/$id.stop"
        elif [[ $(cut -d' ' -f5 "/proc/$pid/stat") == "$pid" ]]; then
            kill -INT -- "-$pid"
        else
            echo 'Termux 콘솔에서 Ctrl+C를 눌러 주세요.' >&2
            exit 1
        fi
    fi
    exit 0
fi
if live "$id"; then echo '이미 실행 중입니다.';exit 1;fi
if [[ $id == @https-RisuPost && ! -s $HOME/RisuPost/save/__password ]]; then
    echo 'RisuPost 비밀번호를 먼저 설정하세요.'
    exit 1
fi
action=$1
kit="$base/kit"
mkdir -p "$kit"
shift 2
for f in manage.sh tailscale.sh bind.cjs; do
    printf '%s' "$1" | base64 -d > "$kit/$f.$$"
    mv "$kit/$f.$$" "$kit/$f"
    shift
done
rm -f "$base/$id.stop"
export RISU_LITE_STOP="$base/$id.stop"
printf '%s %s %s\n' "$$" "$(cut -d' ' -f22 /proc/$$/stat)" "$action" > "$base/$id.pid"
finish(){
    rm -f "$base/$id.pid" "$base/$id.stop"
    for f in "$base/"*.pid; do
        [[ -f $f ]] || continue
        name=${f##*/}
        if live "${name%.pid}"; then return; fi
    done
    termux-wake-unlock || true
}
trap finish EXIT
trap 'exit 130' INT TERM HUP
termux-wake-lock
if [[ $action == ts-* ]]; then
    bash "$kit/tailscale.sh" "$action" "$2"
else
    bash "$kit/manage.sh" "$action" "$id" "$1" "$2" 127.0.0.1 "$kit" "$3" "$4" "$5" "$6" "$7" "$8"
fi
