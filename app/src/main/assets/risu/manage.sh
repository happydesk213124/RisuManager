#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail
umask 077
# Respect the configured source first. Only reselect after a failed install.
export TERMUX_PKG_NO_MIRROR_SELECT=1
export COREPACK_ENABLE_DOWNLOAD_PROMPT=0
# pnpm children must see Node as process.execPath when checking esbuild.
# This fork targets API 28 and supports direct Termux executable launches.
if [[ $2 != RisuPost ]]; then export TERMUX_EXEC__SYSTEM_LINKER_EXEC__MODE=disable; fi
packages() {
    # Keep bootstrap libraries compatible with current packages such as Git.
    local marker="$HOME/.risu-manager/base-ready"
    if [[ ! -f "$marker" ]]; then
        pkg update -y || TERMUX_PKG_NO_MIRROR_SELECT= pkg --check-mirror update -y
        DEBIAN_FRONTEND=noninteractive apt-get -o Dpkg::Options::=--force-confold -y --no-remove upgrade
        touch "$marker"
    fi
    pkg install -y -o Dpkg::Options::=--force-confold "$@" ||
        TERMUX_PKG_NO_MIRROR_SELECT= pkg --check-mirror install -y -o Dpkg::Options::=--force-confold "$@"
}
action=$1 folder=$2 repo=$3 port=$4 address=$5 kit=$6
root="$HOME/$folder"
state="$HOME/.risu-manager/$folder"
trap 'echo "작업이 중단됐습니다. 위 오류를 확인하세요. (줄 $LINENO)"' ERR
die() { echo "$*" >&2; exit 1; }
if [[ $folder =~ ^Custom-[a-f0-9]{32}$ && $repo == @recipe && ( $action == install || $action == run || $action == update ) ]]; then
    [[ ! -L "$root" && -n ${11:-} ]] || die '명령 또는 작업 폴더를 확인하세요.'
    mkdir -p "$root"
    cd "$root"
    export APP_DIR="$root" PORT="$port" HOST=127.0.0.1
    if [[ $action == run && -n ${12:-} ]]; then
        cleanup=${12}
        trap 'bash -eo pipefail -c "$cleanup"' EXIT
        trap 'exit 130' INT TERM HUP
    fi
    bash -eo pipefail -c "${11}"
    exit 0
fi
valid_folder() { [[ $folder == ArchiveCenter2@local || $folder =~ ^[A-Za-z0-9_][A-Za-z0-9_.-]*$ ]]; }
# Only target the packaged AC2 executable and its private database. A PID
# saved before Termux exited may now belong to a different server.
ac_process() {
    local proc=/proc/$1 exe kind arg prev= found=0
    local -a args=()
    [[ -O $proc && -r $proc/cmdline ]] || return 1
    exe=$(readlink "$proc/exe" 2>/dev/null) || return 1
    mapfile -d '' -t args 2>/dev/null < "$proc/cmdline" || return 1
    # termux-exec may launch both binaries through Android's system linker.
    if [[ $exe == /apex/com.android.runtime/bin/linker64 || $exe == /system/bin/linker64 ]]; then
        exe=${args[0]:-}
        [[ $exe == "$PREFIX/bin/mariadbd" || $exe == "$root/versions/"*/bin/ac2 ]] || return 1
        awk -v path="$exe" '$2 ~ /x/ && $6 == path {ok=1; exit} END {exit !ok}' "$proc/maps" 2>/dev/null || return 1
    fi
    if [[ $exe == "$PREFIX/bin/mariadbd" ]]; then
        kind=db
    elif [[ $exe == "$root/versions/"*/bin/ac2 ]]; then
        kind=server
    else
        return 1
    fi
    for arg in "${args[@]}"; do
        if [[ $kind == db ]]; then
            if [[ $arg == --datadir=* ]]; then
                [[ $arg == "--datadir=$root/data/mariadb" ]] || return 1
                found=1
            fi
        elif [[ $prev == -data ]]; then
            [[ $arg == "$root/data" ]] || return 1
            found=1
        fi
        prev=$arg
    done
    [[ $found == 1 && $kind == "$2" ]]
}
ac_stop() {
    local kind=$1 tries=$2 proc pid n stamp
    local -A waiting=()
    for proc in /proc/[0-9]*; do
        pid=${proc##*/}
        [[ -O $proc && $pid != 1 ]] || continue
        ac_process "$pid" "$kind" || continue
        stamp=$(cut -d' ' -f22 "$proc/stat" 2>/dev/null) || continue
        [[ $stamp =~ ^[0-9]+$ ]] || continue
        echo "아카센 $kind · TERM ($pid)"
        kill -TERM "$pid" 2>/dev/null || ! ac_process "$pid" "$kind" || die '종료 권한을 확인하세요.'
        waiting[$pid]=$stamp
    done
    for ((n=0; n<=tries; n++)); do
        for pid in "${!waiting[@]}"; do
            # Never escalate against a newly launched process, even on PID reuse.
            if ! ac_process "$pid" "$kind" || [[ $(cut -d' ' -f22 "/proc/$pid/stat" 2>/dev/null) != "${waiting[$pid]}" ]]; then
                unset 'waiting[$pid]'
            elif ((n==tries)); then
                echo "아카센 $kind · KILL ($pid)"
                kill -KILL "$pid" 2>/dev/null || ! ac_process "$pid" "$kind" || die '종료 권한을 확인하세요.'
            fi
        done
        (( ${#waiting[@]} )) || return 0
        sleep 1
    done
    for pid in "${!waiting[@]}"; do
        if ac_process "$pid" "$kind"; then die '종료되지 않은 아카센 프로세스가 있습니다.'; fi
    done
}
if [[ $action == ac-stop ]]; then
    [[ $folder == @ac-stop && $repo == Flazer31/archive-center-2 ]] || die '아카센 전용 작업입니다.'
    root="$HOME/ArchiveCenter2@local"
    [[ ! -L $root && ! -L $root/data && ! -L $root/versions && ! -L $root/data/mariadb ]] || die '아카센 경로를 확인하세요.'
    [[ -O /proc/$$ && -r /proc/$$/cmdline && -e /proc/$$/exe ]] || die '실행 정보를 확인할 수 없습니다.'
    echo '아카센 종료 확인 중 · 저장이 끝날 때까지 기다려 주세요.'
    ac_stop server 18
    ac_stop db 20
    for file in "$root/data/backend.pid" "$root/data"/mariadb-*.pid; do
        [[ -s $file && ! -L $file ]] || continue
        pid=$(cat "$file" 2>/dev/null) || continue
        if [[ $pid =~ ^[1-9][0-9]*$ ]] && kill -0 "$pid" 2>/dev/null; then
            if [[ ! -e /proc/$pid/exe || ! -r /proc/$pid/cmdline ]]; then
                die '실행 정보를 확인할 수 없어 해당 프로세스를 종료하지 않았습니다.'
            fi
            if ac_process "$pid" server || ac_process "$pid" db; then die '아카센 실행 상태를 다시 확인하세요.'; fi
        fi
    done
    echo '아카센 종료 확인 완료'
    exit 0
fi

if [[ $folder == ArchiveCenter2@local ]]; then
    [[ $repo == Flazer31/archive-center-2 && ! -L $root && ! -L $root/data && ! -L $root/versions && ! -L $root/current ]] ||
        die '아카센 설치 경로를 확인하세요.'
    for pidfile in "$root/data/backend.pid" "$root/data"/mariadb-*.pid; do
        [[ -s $pidfile ]] || continue
        pid=$(cat "$pidfile")
        if [[ $pid =~ ^[1-9][0-9]*$ ]] && kill -0 "$pid" 2>/dev/null; then
            if ac_process "$pid" server || ac_process "$pid" db; then
                die '아카센을 먼저 중지하세요. 세션이 없으면 아카센 카드에서 강제 중지를 누르세요.'
            fi
            [[ -r /proc/$pid/cmdline && -e /proc/$pid/exe ]] || die '기존 프로세스의 실행 정보를 확인할 수 없습니다.'
        fi
    done
    if [[ $action == install || $action == update || $action == run ]]; then
        [[ ${8:-} == arm64-v8a ]] || die '아카센은 ARM64 휴대폰에서 지원합니다.'
        current=""
        if [[ -f $root/current ]]; then
            current=$(cat "$root/current")
            [[ $current =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die '설치 버전 정보가 잘못되었습니다.'
        fi
        if [[ $action == run ]]; then
            [[ -n $current && ! -L $root/versions/$current ]] || die '아카센을 먼저 설치하세요.'
            cd "$root/versions/$current"
            export AC2_DATA_DIR="$root/data" AC2_UPDATE_GITHUB_REPO=off
            echo "아카센 v$current · http://127.0.0.1:$port"
            exec sh 01_AC2_start.sh -listen 127.0.0.1 -port "$port" -data "$AC2_DATA_DIR"
        fi
        if [[ $action == install ]]; then
            [[ -z $current ]] || die '이미 설치되어 있습니다.'
            packages curl jq unzip ca-certificates mariadb
        else
            [[ -n $current ]] || die '먼저 설치하세요.'
        fi
        mkdir -p "$root/versions"
        stage=$(mktemp -d "$root/versions/.download-XXXXXXXX")
        trap 'rm -rf -- "$stage"' EXIT
        download(){ curl -fsSL --proto '=https' --proto-redir '=https' --retry 2 "$1" -o "$2"; }
        download "https://api.github.com/repos/$repo/releases/latest" "$stage/release.json"
        tag=$(jq -er '.tag_name' "$stage/release.json")
        [[ $tag =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ && ( -z ${10:-} || $tag == "${10:-}" ) ]] ||
            die '릴리스가 바뀌었습니다. 버전을 다시 확인하세요.'
        version=${tag#v}
        if [[ -n $current ]]; then
            [[ $current != "$version" ]] || { echo '최신 버전입니다.'; exit 0; }
            [[ $(printf '%s\n' "$current" "$version" | sort -V | tail -1) == "$version" ]] || die '더 높은 버전이 설치되어 있습니다.'
        fi
        asset="ac2-$version-android-arm64.zip"
        digest=$(jq -er --arg name "$asset" '.assets[] | select(.name==$name) | .digest' "$stage/release.json")
        [[ $digest =~ ^sha256:[0-9a-f]{64}$ ]] || die '공식 패키지 해시가 없습니다.'
        echo "Archive Center 2 $tag 다운로드"
        download "https://github.com/$repo/releases/download/$tag/$asset" "$stage/package.zip"
        printf '%s  %s\n' "${digest#sha256:}" "$stage/package.zip" | sha256sum -c -
        unzip -q "$stage/package.zip" -d "$stage/app"
        for part in 01_AC2_start.sh bin/start.sh bin/ac2 bin/ac2-updater archive-center-2.js; do
            [[ -s $stage/app/$part && ! -L $stage/app/$part ]] || die "패키지 파일을 확인하세요. $part"
        done
        chmod 700 "$stage/app/bin/ac2" "$stage/app/bin/ac2-updater"
        [[ ! -e "$root/versions/$version" ]] || die '해당 버전 폴더가 이미 있습니다.'
        printf '%s\n' "$version" > "$stage/current"
        mv -T "$stage/app" "$root/versions/$version"
        mv -T "$stage/current" "$root/current"
        echo "아카센 $tag 적용 완료. 리수에 JS 플러그인을 별도로 등록하세요."
        exit 0
    fi
fi
if [[ $action == reset ]]; then
    valid_folder && [[ -d "$root" && ! -L "$root" ]] ||
        die '삭제할 프로필 경로가 올바르지 않습니다.'
    [[ $(realpath "$root") == "$(realpath "$HOME")/$folder" ]] || die '폴더 경로가 다릅니다.'
    if [[ $folder == ArchiveCenter2@local ]]; then
        [[ -d "$root/versions" ]] || die '아카센 설치 폴더가 아닙니다.'
    elif [[ $folder == RisuPost ]]; then
        [[ $repo == skylight0331/RisuPost && -d "$root/versions" && ! -L "$root/versions" ]] ||
            die 'RisuPost 설치 폴더가 아닙니다.'
    else
        [[ -d "$root/.git" && ! -L "$root/.git" ]] || die '설치 저장소를 확인할 수 없습니다.'
        remote=$(git config --file "$root/.git/config" --get remote.origin.url)
        [[ ${remote%.git} == "https://github.com/$repo" || ${remote%.git} == "git@github.com:$repo" ]] ||
            die '프로필과 실제 저장소가 달라 삭제를 중단했습니다.'
    fi
    rm -rf --one-file-system -- "$root"
    [[ ! -e "$root" ]] || die '폴더 삭제가 완료되지 않았습니다.'
    echo '폴더 삭제 완료'
    exit 0
fi
mkdir -p "$state"
if [[ $action == backup || $action == restore:* || $action == delete:* ]]; then
    valid_folder && [[ ! -L "$HOME/.risu-manager" && ! -L "$state" && ! -L "$root" ]] ||
        die '백업 경로를 확인하세요.'
    if [[ $action != backup ]]; then
        name=${action#*:}
        [[ $name =~ ^(auto-)?[0-9]{8}-[0-9]{6}(-[0-9]{9})?\.tar$ && -f "$state/$name" && ! -L "$state/$name" ]] ||
            die '선택한 백업을 찾을 수 없습니다.'
        file="$state/$name"
        if [[ $action == delete:* ]]; then
            rm -- "$file"
            echo "백업 삭제 완료  $name"
            exit 0
        fi
    fi
    cd "$root"
    dirs=(save backups data user-data)
    if [[ $action == backup ]]; then
        items=()
        for name in "${dirs[@]}"; do
            [[ ! -L $name ]] || die "연결된 폴더는 백업할 수 없습니다. $name"
            if [[ -d $name ]]; then items+=("$name"); fi
        done
        (( ${#items[@]} )) || die '아직 백업할 데이터 폴더가 없습니다.'
        file="$state/$(date +%Y%m%d-%H%M%S-%N).tar"
        tmp=$(mktemp "$state/.backup-XXXXXXXX")
        trap 'rm -f -- "$tmp"' EXIT
        echo "백업 중  $file"
        tar -cf "$tmp" -- "${items[@]}"
        mv -n -- "$tmp" "$file"
        [[ ! -e $tmp ]] || die '같은 이름의 백업이 있습니다.'
        echo '백업 저장 완료'
        exit 0
    fi
    # Stage and validate before moving any live data. Roll back on a failed swap.
    stage=$(mktemp -d "$root/.restore-XXXXXXXX")
    items=()
    committed=0
    finish_restore() {
        trap - EXIT
        if (( ! committed )); then
            for name in "${items[@]}"; do
                if [[ ! -e $stage/new/$name && -d $name ]]; then
                    mv -- "$name" "$stage/new/$name" || die "복원 중단. 원본 보관 위치  $stage/old"
                fi
                if [[ -d $stage/old/$name ]]; then
                    mv -- "$stage/old/$name" "$name" || die "원본 보관 위치  $stage/old"
                fi
            done
        fi
        rm -rf -- "$stage"
    }
    trap finish_restore EXIT
    trap 'exit 130' INT TERM HUP
    mkdir "$stage/new" "$stage/old"
    echo "백업 검사 중  $file"
    tar -xf "$file" -C "$stage/new" --no-same-owner --no-same-permissions
    bad=$(find "$stage/new" ! -type d ! -type f -print -quit)
    [[ -z $bad ]] || die '백업에 링크 또는 특수 파일이 있습니다.'
    shopt -s dotglob nullglob
    for path in "$stage/new"/*; do
        name=${path##*/}
        [[ $name =~ ^(save|backups|data|user-data)$ && -d $path && ! -L $name && ( ! -e $name || -d $name ) ]] ||
            die '백업 폴더 구성이 올바르지 않습니다.'
        items+=("$name")
    done
    (( ${#items[@]} )) || die '비어 있는 백업입니다.'
    for name in "${items[@]}"; do
        if [[ -d $name ]]; then mv -- "$name" "$stage/old/$name"; fi
        mv -- "$stage/new/$name" "$name"
    done
    committed=1
    echo '백업 불러오기 완료'
    exit 0
fi
prune_post() {
    local active=$1 previous dir name
    local LC_ALL=C
    [[ ! -L "$HOME/.risu-manager" && ! -L "$state" && ! -L "$root" && ! -L "$root/versions" ]] || return 0
    [[ $active =~ ^[0-9]+\.[0-9]+\.[0-9]+-apk$ && ! -L versions/$active && -f versions/$active/previous ]] || return 0
    previous=$(cat "versions/$active/previous") || return 1
    [[ $previous =~ ^[0-9]+\.[0-9]+\.[0-9]+(-apk)?$ && $previous != "$active" ]] || return 0
    [[ -s versions/$active/payload.zip && -s versions/$active/librisupost_android.so ]] || return 0
    for dir in versions/*; do
        name=${dir##*/}
        [[ -d $dir && ! -L $dir && $name != "$active" && $name != "$previous" ]] || continue
        if [[ $name == 0.10.3 && -f $dir/server ]] ||
           [[ $name =~ ^[0-9]+\.[0-9]+\.[0-9]+-apk$ && -f $dir/previous && -f $dir/librisupost_android.so ]]; then
            [[ -f $dir/payload.zip ]] || continue
            rm -f -- "$dir"/{payload.zip,server,librisupost_android.so,previous} || return 1
            rmdir -- "$dir" 2>/dev/null || echo "추가 파일이 있어 폴더 유지: $dir"
        fi
    done
}
# Only the manager APK is on the Java class path. The downloaded APK is data.
manager_apk=${7:-}
abi=${8:-}
post_bridge() {
    [[ -r "$manager_apk" ]] || die '관리 앱을 다시 열고 시도하세요.'
    if [[ $1 == test || $1 == run ]]; then
        local library="$2/librisupost_android.so"
        [[ -f "$library" && ! -L "$library" ]] || die '서버 라이브러리를 확인하세요.'
        chmod 400 "$library"
        [[ ! -w "$library" ]] || die '읽기 전용 설정에 실패했습니다.'
        echo "Risu Manager 0.130.0 · 서버 권한 $(stat -c '%a' "$library")"
    fi
    LD_PRELOAD= LD_LIBRARY_PATH= CLASSPATH="$manager_apk" /system/bin/app_process /system/bin dev.risupost.local.NativeServer "$@"
}
update_post() {
    local old version url hash release
    old=0.0.0
    if [[ -f current ]]; then old=$(cat current); fi
    [[ $old =~ ^[0-9]+(\.[0-9]+)+(-apk)?$ ]] || die '현재 버전 표시를 확인하세요.'
    [[ $abi == arm64-v8a || $abi == x86_64 ]] || die '지원하지 않는 CPU입니다.'
    stage=$(mktemp -d "$root/versions/.update-XXXXXXXX")
    trap 'if [[ $stage == "$root"/versions/.update-???????? ]]; then rm -rf -- "$stage"; fi' EXIT
    echo '공식 APK 버전 확인 중'
    curl -fsSL --proto '=https' --retry 2 https://api.github.com/repos/skylight0331/RisuPost/releases/latest -o "$stage/meta"
    post_bridge meta "$stage/meta" "$abi"
    { read -r version; read -r url; read -r hash; } < "$stage/meta.info"
    [[ -z $target || v$version == "$target" ]] || die '새 릴리스가 나왔습니다. 버전을 다시 확인하세요.'
    [[ $version =~ ^[0-9]+(\.[0-9]+)+$ ]] || die '버전 확인 실패'
    if [[ $old == "$version-apk" ]]; then
        echo '최신 버전입니다.'
        prune_post "$old" || echo '일부 이전 파일을 정리하지 못했습니다.'
        return
    fi
    if [[ $(printf '%s\n' "${old%-apk}" "$version" | sort -V | tail -1) != "$version" ]]; then
        die '설치된 버전이 더 높아 변경하지 않았습니다.'
    fi
    release="$root/versions/$version-apk"
    [[ ! -e "$release" ]] || die "기존 버전 폴더가 있습니다. $release"
    echo "RisuPost $version 공식 APK 다운로드"
    curl -fL --proto '=https' --retry 2 "$url" -o "$stage/release.apk"
    post_bridge extract "$stage" "$abi" "$hash"
    rm -f "$stage/release.apk" "$stage/meta" "$stage/meta.info"
    mkdir "$stage/check"
    (cd "$stage/check" && post_bridge test "$stage" "$stage/check")
    rm -rf -- "$stage/check"
    printf '%s\n' "$old" > "$stage/previous"
    printf '%s\n' "$version-apk" > "$stage/current.new"
    mv "$stage" "$release"
    mv "$release/current.new" current
    prune_post "$version-apk" || echo '일부 이전 파일을 정리하지 못했습니다.'
    echo "RisuPost $version 적용 완료. 기존 저장 위치: $root/save"
}
if [[ $action == run ]]; then
    cd "$root"
    export PORT="$port" RISUBARD_HOST="$address" POCKETRISU_HOST="$address"
    echo "http://$address:$PORT"
    if [[ $folder == RisuPost ]]; then
        release="$root/versions/$(cat current)"
        if [[ -f "$release/librisupost_android.so" ]]; then
            # Deliver the terminal's Ctrl+C byte to JNI so stop() can flush SQLite.
            saved_tty=$(stty -g)
            trap 'stty "$saved_tty"' EXIT
            stty -icanon -isig -echo min 1 time 0
            post_bridge run "$release" "$root" "$port"
            exit 0
        fi
        export RISUPOST_APP_ZIP="$release/payload.zip"
        exec "$release/server"
    fi
    exec node --max-old-space-size=2048 --require "$kit/bind.cjs" server/node/server.cjs
fi

target=${10:-}
if [[ $folder == RisuPost ]]; then
    if [[ $action == install ]]; then
        [[ ! -e "$root/current" ]] || die '이미 설치되어 있습니다.'
        mkdir -p "$root/versions"
    fi
    cd "$root"
    update_post
else
    branch=${9:-}
    if [[ $action == install ]]; then packages git openssl; fi
    options=()
    if [[ -n $branch ]]; then
        git check-ref-format --branch "$branch" >/dev/null || die "잘못된 브랜치 이름입니다. $branch"
        options=(--branch "$branch")
    fi
    if [[ $action == install && ! -e "$root" ]]; then
        git clone --depth 1 "${options[@]}" "https://github.com/$repo.git" "$root"
    fi
    cd "$root"
    [[ -d .git && -f scripts/termux/build.sh ]] || die 'Termux 빌드 스크립트가 없는 저장소입니다.'
    remote=$(git remote get-url origin)
    [[ ${remote%.git} == "https://github.com/$repo" || ${remote%.git} == "git@github.com:$repo" ]] || die "기존 저장소가 다릅니다. $remote"
    if [[ -n $branch && $(git symbolic-ref -q HEAD) != "refs/heads/$branch" ]]; then
        die "설치 폴더의 브랜치가 지정한 브랜치와 다릅니다. $branch"
    fi
    if [[ $action == install ]]; then
        bash scripts/termux/build.sh
    else
        if [[ -n $branch ]]; then
            git pull --ff-only origin "refs/heads/$branch"
        elif [[ -n $target ]]; then
            [[ $target =~ ^v?[0-9]+(\.[0-9]+){1,3}$ ]] || die '릴리스 버전을 확인하세요.'
            git fetch origin "refs/tags/$target"
            git merge --ff-only FETCH_HEAD
            [[ $(git rev-parse HEAD) == "$(git rev-parse 'FETCH_HEAD^{commit}')" ]] ||
                die '현재 설치가 릴리스보다 앞서 있어 변경하지 않았습니다.'
        else
            git pull --ff-only
        fi
        GYP_DEFINES="android_ndk_path=''" pnpm install --frozen-lockfile
        NODE_OPTIONS="--max-old-space-size=2048" pnpm build
    fi
    test -s dist/index.html
    ver=$(node -p "JSON.parse(require('fs').readFileSync('package.json','utf8')).version" 2>/dev/null || true)
    [[ $ver =~ ^v?[0-9]+(\.[0-9]+){1,3}$ ]] || ver=""
    printf '%s %s\n' "$(git rev-parse --short HEAD)" "$ver" > "$state/version"
fi
echo '작업 완료'

