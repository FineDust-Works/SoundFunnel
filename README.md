# SoundFunnel

![SoundFunnel](assets/brand/cover.png)

Windows PC의 소리를 같은 Wi-Fi/LAN에 연결된 Android 기기로 전달합니다. 휴대폰에 연결한 이어폰으로 PC 소리와 다른 앱의 소리를 함께 들을 수 있습니다.

## 다운로드·설치

[최신 릴리즈 다운로드](https://github.com/FineDust-Works/SoundFunnel/releases/latest)

- **Windows 11 · x64:** `SoundFunnel-Setup-0.7.4-windows-x64.exe`를 실행해 설치한 뒤 시작 메뉴에서 SoundFunnel을 엽니다. 관리자 권한이나 별도의 .NET 설치는 필요하지 않습니다. 설치 없이 쓰려면 ZIP을 모두 압축 해제하고 `SoundFunnel.exe`를 실행하세요.
- **Android 8.0 이상:** `SoundFunnel-android.apk`를 휴대폰에 내려받아 설치합니다. 설치를 진행하는 브라우저나 파일 앱의 **이 출처 허용**이 필요할 수 있습니다. 현재 APK는 디버그 서명 시제품입니다.

Windows 설치 파일은 코드 서명이 없어 게시자 확인 경고가 표시될 수 있습니다. 릴리즈의 `SHA256SUMS.txt`로 다운로드한 파일의 해시를 확인할 수 있습니다.

## 연결하기

1. PC와 휴대폰을 같은 Wi-Fi/LAN에 연결하고 Windows 송신기를 실행합니다.
2. Windows 방화벽 안내가 나오면 신뢰하는 **개인 네트워크**에서 허용합니다.
3. 휴대폰에 이어폰을 연결하고 앱의 **QR 스캔으로 바로 연결**로 PC 화면의 QR을 스캔합니다. 직접 주소와 연결 코드를 입력해도 됩니다.
4. PC에서 소리를 재생합니다. Android 앱에서 PC 소리의 음량과 음소거를 조절할 수 있습니다.

연결되지 않으면 PC의 Wi-Fi/이더넷 주소를 확인하세요. 게스트 Wi-Fi, VPN, 공유기의 기기 간 통신 차단이 원인일 수 있습니다. 오디오·앱 업데이트는 TCP `45781`, PC 자동 검색은 UDP `45782`를 사용합니다.

## 실행·업데이트

- **Windows:** 기본으로 로그인 시 자동 시작합니다. 창을 닫으면 트레이에 남으며, 완전히 끄려면 트레이의 **종료 · PC 음소거 복원**을 누릅니다. 자동 시작은 송신기 창에서 끌 수 있습니다.
- **PC 스피커:** 휴대폰이 PC 소리를 재생하는 동안 자동으로 음소거하고, 연결 해제 시 이전 상태로 복원합니다. 송신기가 강제 종료되어 음소거가 남으면 Windows에서 직접 해제하세요.
- **Android:** 화면을 꺼도 수신하며 연결이 끊기면 재연결을 시도합니다. 계속 끊기면 앱의 배터리 제한을 해제하세요. Android 15 이상에서는 재부팅 후 복구 알림을 눌러 연결합니다.
- **업데이트·제거:** 두 앱 모두 GitHub 최신 릴리즈에서 새 버전을 확인합니다. Windows 송신기는 시작 후와 12시간마다 자동으로 확인하며(송신기 창에서 끌 수 있음), 송신기 창의 **업데이트 확인**으로 직접 확인할 수도 있습니다. 설치 파일로 설치한 송신기는 버튼 한 번으로 새 설치 파일을 받아 검증한 뒤 설치하고 다시 실행합니다. ZIP 사용자는 릴리즈 페이지가 열리므로 새 ZIP을 기존 폴더에 압축 해제하고 `updates` 폴더도 유지하세요. 설치 버전은 Windows 설정의 **앱 → 설치된 앱**에서 제거할 수 있으며 사용자 설정은 보존됩니다. Android는 앱의 **업데이트 확인 → 새 버전 다운로드 → 업데이트 설치**를 사용합니다. 인터넷에 연결할 수 없으면 연결된 PC가 제공하는 APK를 사용하며, 같은 서명으로 만든 새 버전만 설치할 수 있습니다.

## 알아둘 점

- 신뢰하는 개인 LAN에서만 사용하세요. 전송은 암호화되지 않으며 인터넷 중계는 지원하지 않습니다. 포트 포워딩하거나 연결 코드가 포함된 QR을 공개하지 마세요.
- Wi-Fi와 Bluetooth 상태에 따라 지연·끊김이 발생할 수 있습니다. 게임용 저지연은 보장하지 않습니다.
- PC가 절전 상태이거나 꺼져 있으면 전송되지 않습니다. 휴대폰의 절전 정책으로 백그라운드 수신이 중지될 수 있습니다.
- 이어폰이 끊기면 휴대폰 스피커로 소리가 날 수 있습니다. DRM 보호 오디오는 캡처되지 않을 수 있습니다.

## 소스 빌드

Windows는 .NET 10 SDK, Android는 JDK 17/21 및 Android SDK 36이 필요합니다. Android SDK 경로는 `ANDROID_HOME` 또는 `android/local.properties`에 지정합니다.

```powershell
# Windows 송신기
dotnet publish windows/SoundFunnel -c Release -r win-x64 --self-contained true -o dist/windows

# Android 수신기 및 PC에서 제공할 업데이트 파일
.\android\gradlew.bat -p android assembleDebug
.\tools\package-update.ps1
```

APK 출력: `android/app/build/outputs/apk/debug/app-debug.apk`

Windows 설치 파일은 [Inno Setup 6](https://jrsoftware.org/isdl.php) 설치 후 `ISCC.exe`가 PATH에 있는 상태에서 `.\tools\package-installer.ps1`로 만듭니다. 컴파일러 경로는 `-Compiler`로 지정할 수 있습니다.
