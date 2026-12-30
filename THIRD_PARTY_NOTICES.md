# Third-party notices / OSSクレジット

このアプリは以下のOSSを利用しています。各ライブラリの著作権者・ライセンス条件を尊重し、改変・再配布時は各ライセンスとNOTICEの条件を確認してください。アプリ内の「設定 › オープンソースライセンス」からも帰属情報とApache License 2.0全文を確認できます。

| Component | Version | Copyright / Attribution | License |
|---|---:|---|---|
| AndroidX CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`, `camera-video`, `camera-effects`) | 1.4.1 | Copyright (c) The Android Open Source Project | Apache License 2.0 |
| AndroidX Activity Compose (`activity-compose`) | 1.10.0 | Copyright (c) The Android Open Source Project | Apache License 2.0 |
| AndroidX Compose UI / Foundation / Material 3 | Compose BOM 2024.12.01 | Copyright (c) The Android Open Source Project | Apache License 2.0 |
| AndroidX Lifecycle Runtime KTX | 2.8.7 | Copyright (c) The Android Open Source Project | Apache License 2.0 |
| AndroidX Lifecycle Runtime Compose | 2.8.7 | Copyright (c) The Android Open Source Project | Apache License 2.0 |
| AndroidX ExifInterface (`exifinterface`) | 1.4.2 | Copyright (c) The Android Open Source Project | Apache License 2.0 |
| Kotlin standard library / Kotlin Gradle plugins | 2.0.21 | Copyright (c) JetBrains s.r.o. and Kotlin Programming Language contributors | Apache License 2.0 |
| Gradle Wrapper (repository build tooling; not packaged in the APK) | 8.10.2 | Copyright (c) Gradle Inc. and Gradle contributors | Apache License 2.0 |

各プロジェクトの公式情報:

- AndroidX: <https://developer.android.com/jetpack/androidx>
- CameraX: <https://developer.android.com/media/camera/camerax>
- CameraX effects API: <https://developer.android.com/reference/androidx/camera/effects/OverlayEffect>
- Jetpack Compose: <https://developer.android.com/jetpack/compose>
- AndroidX ExifInterface: <https://developer.android.com/jetpack/androidx/releases/exifinterface>
- Kotlin: <https://kotlinlang.org/license.html>
- Apache License 2.0: <https://www.apache.org/licenses/LICENSE-2.0>

Apache License 2.0の全文はリポジトリの [`LICENSE`](LICENSE) およびアプリ内リソース `app/src/main/res/raw/apache_2_0.txt` に収録しています。著作権・帰属情報はルートの [`NOTICE`](NOTICE) と `app/src/main/res/raw/third_party_notices.txt` にも収録し、アプリ内のライセンス画面から両方を確認できます。AndroidX・Kotlinの依存はApache-2.0の範囲に限定し、GPL/LGPL、Adobe DNG SDK、Open Camera由来コードは採用していません。推移依存の追加・更新時は、配布物に含まれる実際の依存グラフのライセンスを再確認し、本一覧とアプリ内表示を更新してください。

## 撮影音について

本アプリはシャッター音を無効化・抑止する設定や経路を提供しません。OSおよび端末が強制する撮影音動作を迂回しません。
