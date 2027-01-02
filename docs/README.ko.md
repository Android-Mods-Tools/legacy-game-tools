# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · 한국어 · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

**요구 사양** ARM64 Android 16(API 36) 이상, root 환경, Vector 등 `Xposed API 102` 지원 프레임워크

Legacy Game Tools는 D4DJ D4U 및 SEKAI 체험판이 최신 Android에서 실행 직후 충돌하는 문제를 수정하는 호환성 모듈입니다. 게임별로 활성화할 수 있으며, SEKAI에서는 라이프 감소 방지와 대기 시간 단축 옵션도 설정할 수 있습니다.

## 지원 게임

| 게임 | 지원 버전 | 패키지 이름 |
| --- | --- | --- |
| D4DJ D4U 체험판 | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| SEKAI 체험판 | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

시작 호환성 수정은 위 체험판에 포함된 특정 `arm64-v8a` Unity 엔진 빌드에만 적용됩니다. 같은 이름의 다른 앱, 정식판, 엔진 빌드가 다른 버전은 대상이 아닙니다.

게임을 설치하기 전에도 Legacy Game Tools에서 설정을 미리 저장할 수 있으며, 프레임워크에서 대상 게임을 선택해 두면 설치 후 첫 실행부터 적용됩니다.

## 주요 기능

### 시작 호환성 수정(공통)

구버전 Unity의 메모리 추적 처리는 최신 Android에서 메모리가 넓은 주소 범위에 분산 배치될 때 추적 테이블 공간이 부족해져 충돌할 수 있습니다. 모듈은 기존 테이블에 들어가지 않는 주소만 보조적으로 기록하며, 실제 메모리 할당 및 해제는 게임 본체가 그대로 수행합니다.

### SEKAI 체험판 전용 옵션

아래 기능은 **1.0.0 / code 200005**에서 **호환성 수정 사용**이 켜져 있을 때만 활성화됩니다. SEKAI 카드에서 변경한 설정은 다음 게임 프로세스 시작 시 반영됩니다.

- **[영숫자 2자리 BPM ID 읽기](sekai-bpm.md)**는 시작 호환성 수정과 함께 자동 활성화됩니다. `0A`, `ZZ` 같은 ID를 읽을 수 있게 하며 BPM 값·노트 타이밍·오디오는 변경하지 않습니다.
- **라이브 중 라이프 감소 방지**(기본값 켜짐)는 라이프 차감만 막고 미스 판정, 점수, 콤보, 회복은 유지합니다. 곡 완주 및 결과 화면 도달은 실기기에서 미검증 상태입니다. [라이프 감소 억제 상세](sekai-life.md)

**[타이틀 및 라이브 시작 대기 시간 단축](sekai-flow.md)**에는 개별 전환 가능한 두 설정이 있으며 모두 기본값이 켜짐입니다. 데이터 로드, 인증, 음악과 노트의 동기화는 유지됩니다.

- **탭하여 타이틀 콜 건너뛰기**를 사용하면 타이틀 콜 대기 중이나 재생 중에 탭해 음성 종료를 기다리지 않고 진행할 수 있습니다.
- **라이브 시작 흰색 전환 단축**은 흰색 페이드 시작 전 지연을 제거하면서 페이드 길이와 파티클 연출은 유지합니다. 솔로 라이브에서는 오디오 준비 후 페이드와 게임 본래 전환 표시가 모두 끝난 것을 확인하고 다음 프레임에서 6초 고정 대기를 종료합니다(완료 확인 불가 시 기존처럼 약 6초 대기).

### 앱 화면, 테마 및 라이선스

- 게임별 카드에서 설치 전 사전 설정과 마지막 실행 시 호환성 수정 적용 상태를 확인할 수 있으며, 설치된 게임은 **게임 열기**로 바로 실행할 수 있습니다.
- Material 3 화면에서 **Material You(Dynamic Color)**를 켜면 배경화면 색상에 맞춘 테마를 사용합니다(끄거나 미지원 기기에서는 기본 블루 테마).
- 전체 화면 **오픈 소스 라이선스**에서 앱과 각 구성 요소의 라이선스 및 고지를 이름·라이선스·ID로 검색하고 본문을 복사할 수 있습니다.

## 지원 언어

앱은 총 10개 언어를 지원하며, Android 13 이상 OS의 **앱 언어** 설정(`android:localeConfig`)에서 앱별로 표시 언어를 전환할 수 있습니다.

- 日本語 (`ja`)
- English (`en`)
- 한국어 (`ko`)
- 简体中文 (`zh-CN`)
- 繁體中文 (`zh-TW`)
- Русский (`ru`)
- Português (Brasil) (`pt-BR`)
- Bahasa Indonesia (`id`)
- Türkçe (`tr`)
- Español (`es`)

## 안전성 및 성능 설계

### 충돌 보호(CrashGuard)

호환성 수정이 꺼져 있을 때의 충돌은 집계하지 않습니다. 켜진 상태에서 3회 연속 정상 시작에 실패하면 다음 실행부터 해당 게임의 호환성 후크를 자동으로 일시 중지합니다. `ApplicationExitInfo`로 정상 종료를 오탐지하지 않도록 확인하며, 이전 실행으로부터 10분이 지났다면 이전 실패는 포함하지 않습니다.

앱에 **충돌 보호로 일시 중지됨**이 표시되면 해당 게임의 **충돌 보호 초기화**를 선택해 확정하세요. 다음 실행부터 후크가 다시 활성화되며, 모듈·게임·OS 빌드가 변경되어도 자동으로 초기화됩니다.

### 동적 후크 탐색 및 캐시

SEKAI의 **탭하여 타이틀 콜 건너뛰기**가 켜진 경우에만 백그라운드에서 Unity 포커스 변경 핸들러를 탐색하며, 게임 APK·모듈 버전·OS 빌드별로 캐시해 유효한 동안 재탐색을 생략합니다.

### 부팅 후 첫 잠금 해제

설정이나 캐시를 사용하는 후크는 [부팅 후 첫 잠금 해제](first-unlock.md)를 기다린 뒤 초기화합니다. Android 잠금 해제 알림을 사용하므로 폴링이나 상주 서비스가 필요 없으며 이후 일반 재잠금에서 반복 초기화되지 않습니다.

### 경량화 및 핫 리로드

릴리스 빌드는 R8로 코드를 최적화해 게임 프로세스의 DEX 메모리 사용량을 줄이고, 네이티브 라이브러리를 `arm64-v8a`, 언어 리소스를 지원하는 10개 언어(`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`)로 한정해 APK 크기를 줄였습니다.

게임이 네이티브 호환 라이브러리를 로드한 후에는 핫 리로드를 보류합니다. 업데이트를 반영하려면 게임을 완전히 종료한 뒤 다시 실행하세요.

## 설치 및 사용 방법

1. [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) 또는 [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager)에서 서명된 릴리스 APK를 설치합니다.
2. root 환경에서 Vector 등 `Xposed API 102` 지원 프레임워크를 열고 Legacy Game Tools를 활성화한 뒤 위 체험판 2개만 대상으로 선택합니다(SystemUI나 시스템 프레임워크는 불필요).
3. Legacy Game Tools에서 대상 게임의 **호환성 수정 사용**이 켜져 있는지 확인하고, 필요 시 SEKAI 옵션을 조정합니다.
4. 게임이 실행 중이라면 완전히 종료 후 다시 실행합니다. 게임 APK나 저장 데이터 수정, 기기 재부팅은 필요하지 않습니다.

**비활성화하려면** 대상 게임의 **호환성 수정 사용**을 끄거나 프레임워크에서 모듈을 끈 뒤 게임을 재시작하세요. 게임 데이터를 삭제할 필요는 없습니다.

## 동작 확인 범위 및 제한 사항

두 체험판의 온라인 서비스는 종료되었습니다. 이 모듈은 서버 연결을 복구하거나 게임 데이터를 배포하지 않으며, 통신 대기 이후 진행이나 전체 동작을 보장할 수 없습니다.

**Android 17 / Galaxy S26 Ultra** 실기기 확인 범위는 다음과 같습니다.

| 게임 | 확인된 동작 |
| --- | --- |
| D4DJ D4U | 통신 대기 화면(Connecting…)까지 진입 |
| SEKAI | 시작 주의 문구 표시, 재생 중인 타이틀 콜 탭으로 라이브 메뉴 이동, 흰색 전환 후 라이브 시작. [실기기 검증 기록](sekai-flow-validation.md) |

다른 OS 버전과 기기에서의 동작은 미확인 상태입니다. Legacy Game Tools는 비공식 호환성 모듈이며 각 게임 권리자와 무관합니다.

## 라이선스 및 관련 문서

Legacy Game Tools는 [MIT License](../LICENSE)로 배포됩니다. 게임 바이너리, 이미지·오디오, Unity 라이브러리는 포함하지 않습니다.

### 개발자 문서

- [시작 충돌 원인 및 호환성 수정 구현](development.md)
- [빌드 환경](build-environment.md)
- [서명 및 릴리스 절차](releasing.md)
- [CPU·메모리 효율 및 검증 범위](efficiency.md)

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
