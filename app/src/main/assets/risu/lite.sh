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
export PATH="$PREFIX/bin:$HOME/bin:$PATH"
socket="$HOME/.tailscale/tailscaled.sock"
ts_state(){
    if ! command -v tailscale >/dev/null; then
        if command -v tailscaled-start >/dev/null; then echo incomplete; else echo -; fi
        return
    fi
    local data state
    data=$(timeout 3 tailscale --socket="$socket" status --json 2>/dev/null) || true
    state=$(printf '%s\n' "$data" | sed -n 's/.*"BackendState"[[:space:]]*:[[:space:]]*"\([A-Za-z]*\)".*/\1/p' | head -1)
    if [[ -n $state ]]; then echo "$state"
    elif command -v tailscaled-start >/dev/null; then echo installed
    else echo incomplete; fi
}
listening(){
    [[ $1 =~ ^[0-9]{4,5}$ && $1 -ge 1024 && $1 -le 65535 ]] &&
        timeout 1 bash -c 'exec 3<>/dev/tcp/127.0.0.1/"$1"' bash "$1" 2>/dev/null
}
if [[ $1 == probe ]]; then
    echo "ts|$(ts_state)|$3"
    if listening "$3"; then echo online; fi
    if [[ $2 == RisuPost && ! -s $HOME/RisuPost/save/__password ]]; then echo password; fi
    exit 0
fi

if [[ $1 == status ]]; then
    shift
    printf 'OK\n'
    for item in "$@"; do
        id=${item%%:*}
        port=${item#*:}
        [[ $id =~ ^[A-Za-z0-9_@][A-Za-z0-9_.@-]*$ ]] || exit 2
        dir="$HOME/$id"
        state="$HOME/.risu-manager/$id"
        version=-; branch=-; job=-
        if live "$id"; then job=$action; fi
        if [[ $id == @tailscale ]]; then
            version=$(ts_state)
        elif [[ $id == @login || $id == @https-* ]]; then
            if [[ $job != - && -s $base/$id.link ]]; then
                branch=$(head -c 1000 "$base/$id.link" 2>/dev/null || true)
            fi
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
        online=-
        if [[ $port != "$id" ]] && listening "$port"; then online=online; fi
        echo "$id|$version|$job|$branch|$online"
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
rm -f "$base/$id.stop" "$base/$id.link"
export RISU_LITE_STOP="$base/$id.stop"
printf '%s %s %s\n' "$$" "$(cut -d' ' -f22 /proc/$$/stat)" "$action" > "$base/$id.pid"
finish(){
    rm -f "$base/$id.pid" "$base/$id.stop" "$base/$id.link"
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
if [[ $action == ts-login || $action == ts-serve ]]; then
    # Keep the interactive terminal, forwarding only Tailscale links to Lite.
    set -o pipefail
    bash "$kit/tailscale.sh" "$action" "$2" 2>&1 | while IFS= read -r line; do
        printf '%s\n' "$line"
        case "$line" in
            *https://*)
                url="https://${line#*https://}"
                url=${url%%[[:space:]]*}
                case "$url" in
                    https://login.tailscale.com/*|https://controlplane.tailscale.com/*|https://*.ts.net/*|https://*.ts.net:*)
                        printf '%s' "$url" > "$base/$id.link" ;;
                esac ;;
        esac
    done
elif [[ $action == ts-* ]]; then
    bash "$kit/tailscale.sh" "$action" "$2"
else
    bash "$kit/manage.sh" "$action" "$id" "$1" "$2" 127.0.0.1 "$kit" "$3" "$4" "$5" "$6" "$7" "$8"
fi
