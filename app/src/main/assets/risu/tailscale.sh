#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail
umask 077
export PATH="$PREFIX/bin:$HOME/bin:$PATH"
action=$1 port=$2
socket="$HOME/.tailscale/tailscaled.sock"
ts() { tailscale --socket="$socket" "$@"; }

case "$action" in
    ts-install)
        if command -v tailscaled-start >/dev/null; then
            echo '이미 설치된 tailscaled-start를 사용합니다.'
            exit 0
        fi
        [[ $(dpkg --print-architecture) == aarch64 ]] || { echo 'ARM64 전용 설치 파일입니다.'; exit 1; }
        tmp=$(mktemp -d)
        deb="$tmp/tailscale-termux_1.106.5_aarch64.deb"
        trap 'rm -f "$deb"; rmdir "$tmp" || true' EXIT
        curl -fLSs --retry 2 "https://github.com/bropines/tailscale-termux-cli/releases/download/v1.106.5/tailscale-termux_1.106.5_aarch64.deb" -o "$deb"
        echo "2f6b840e77959daea599e176d2d9e399a3c2bf905403f3254b67b23a4a380c52  $deb" | sha256sum -c -
        apt-get update
        apt-get -y --no-remove -o Dpkg::Options::=--force-confold install "$deb"
        command -v tailscaled-start
        echo '설치 완료. 관리 화면에서 실행을 누르세요.'
        ;;
    ts-run)
        termux-wake-lock && tailscaled-start || exit 1
        # The helper returns after daemonizing. Keep the managed session alive.
        trap 'tailscaled-stop; exit 0' INT TERM HUP
        echo 'Tailscale 시작 완료. 이 세션에서 Ctrl+C를 누르면 데몬을 중지합니다.'
        for attempt in {1..20}; do
            [[ -S "$socket" ]] && break
            sleep 1
        done
        if [[ ! -S "$socket" ]]; then echo "소켓을 확인하세요. $socket"; exit 1; fi
        echo '로그인이 필요하면 관리 화면의 로그인 버튼을 누르세요.'
        ts status || true
        while [[ -S "$socket" ]]; do
            sleep 5
            if ! ts status --json >/dev/null 2>&1; then
                sleep 2
                ts status --json >/dev/null 2>&1 || { echo '데몬 응답이 없습니다.'; exit 1; }
            fi
        done
        ;;
    ts-login)
        ts up
        ts status
        ;;
    ts-serve)
        [[ "$port" =~ ^[0-9]+$ && "$port" -ge 1024 && "$port" -le 65535 ]] || exit 2
        echo "로컬 서버  http://127.0.0.1:$port"
        echo '최초 실행 시 링크가 표시되면 브라우저에서 로그인 또는 HTTPS 사용을 승인하세요.'
        echo '아래에 표시되는 https:// 주소를 같은 Tailscale 네트워크의 PC에서 여세요.'
        exec tailscale --socket="$socket" serve --https="$port" "http://127.0.0.1:$port"
        ;;
    *) exit 2 ;;
esac
