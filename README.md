# Risu Manager

Android 휴대폰에서 RisuPost, PocketRisu, RisuBard, Archive Center 2 서버를 설치하고 실행하는 비공식 Termux 기반 관리 앱입니다.

> **기존 Termux나 Full을 삭제하면 서버 데이터와 내부 백업도 지워집니다.** 앱을 삭제하기 전에 PC나 앱 외부 저장소에 백업하고 파일이 열리는지 확인하세요.

[Full APK 다운로드](https://github.com/happydesk213124/RisuManager-Full/releases/latest) · [Lite APK 다운로드](https://github.com/happydesk213124/RisuManager-Lite/releases/latest) · [설치와 사용법](RISU-MANAGER.md)

| 에디션 | 설치 대상 |
| --- | --- |
| **Full** | Termux가 포함되어 있습니다. 기존 Risu Manager 사용자는 서버를 중지하고 그대로 덮어 설치하세요. 원본 Termux와 패키지명이 같고 서명이 달라 함께 설치할 수 없습니다. |
| **Lite** | 기존 Termux를 유지할 때 선택하세요. 원본 Termux를 한 번 실행한 뒤 Lite의 **연결 설정**에서 명령 실행 권한을 설정합니다. |

## 주요 기능

- Tailscale 아래에 자주 쓰는 프로필을 ★로 고정합니다.
- 서버별 세션과 로그를 관리하고 Tailscale HTTPS 주소를 생성합니다.
- GitHub 포크와 브랜치를 등록하고 서버별 새 버전을 확인합니다.
- 고급 프로필에 설치, 실행, 업데이트, 중지 후 정리 명령을 작성하거나 JSON으로 공유합니다.
- 앱 업데이트에서 현재 에디션에 맞는 APK의 해시와 서명을 확인한 뒤 Android 설치 화면을 엽니다.

고급 명령은 Termux 안의 모든 데이터에 접근할 수 있습니다. 출처가 불분명한 프로필은 실행하지 마세요.

## 빌드와 출처

[빌드 방법](RISU-MANAGER.md#소스와-빌드) · [원본 Termux 안내](TERMUX-README.md)

[Termux](https://github.com/termux/termux-app/tree/29e2f153cbc2434c7a448b16125cd800889ccf15)를 수정해 서버 관리 화면, Lite 연동 앱과 설치 스크립트를 추가했습니다. GPL-3.0-only로 배포하며 [기존 라이선스와 예외](LICENSE.md)를 유지합니다. [GPL 원문](COPYING)

서버와 도구는 설치 시 각 프로젝트에서 내려받습니다.

- [RisuPost](https://github.com/skylight0331/RisuPost)
- [PocketRisu](https://github.com/PocketRisu/PocketRisu)
- [RisuBard](https://github.com/rpaddict/RisuBard)
- [Archive Center 2](https://github.com/Flazer31/archive-center-2)
- [tailscale-termux-cli](https://github.com/bropines/tailscale-termux-cli)

**앱 삭제 전에는 반드시 외부에 백업하세요.**
