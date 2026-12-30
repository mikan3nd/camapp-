# Third-party notices / OSSクレジット

このアプリは以下のOSSを利用しています。各ライブラリの著作権者・ライセンス条件を尊重し、改変・再配布時は各ライセンスとNOTICEの条件を確認してください。アプリ内の「設定 › オープンソースライセンス」からも帰属情報とApache License 2.0全文を確認できます。

| 正式名称 / Component | Version | Copyright / Attribution | 公式リンク | License |
|---|---:|---|---|---|
| AndroidX CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`, `camera-video`, `camera-effects`) | 1.5.2 | Copyright (c) The Android Open Source Project | [CameraX release notes](https://developer.android.com/jetpack/androidx/releases/camera) | Apache License 2.0 |
| AndroidX Media3 Common (`media3-common`) | 1.9.0 | Copyright (c) The Android Open Source Project | [Media3 release notes](https://developer.android.com/jetpack/androidx/releases/media3) | Apache License 2.0 |
| AndroidX Media3 Effect (`media3-effect`) | 1.9.0 | Copyright (c) The Android Open Source Project | [Media3 Effect API](https://developer.android.com/reference/androidx/media3/effect/package-summary) | Apache License 2.0 |
| AndroidX Media3 Transformer (`media3-transformer`) | 1.9.0 | Copyright (c) The Android Open Source Project | [Media3 Transformer](https://developer.android.com/media/media3/transformer) | Apache License 2.0 |
| AndroidX Media3 runtime transitive artifacts (`media3-container`, `media3-database`, `media3-datasource`, `media3-decoder`, `media3-exoplayer`, `media3-extractor`, `media3-inspector`, `media3-muxer`) | 1.9.0 | Copyright (c) The Android Open Source Project | [Media3 release notes](https://developer.android.com/jetpack/androidx/releases/media3) | Apache License 2.0 |
| AndroidX Activity Compose (`activity-compose`) | 1.10.0 | Copyright (c) The Android Open Source Project | [AndroidX Activity release notes](https://developer.android.com/jetpack/androidx/releases/activity) | Apache License 2.0 |
| AndroidX Compose UI / Foundation / Material 3 | Compose BOM 2024.12.01 | Copyright (c) The Android Open Source Project | [Jetpack Compose](https://developer.android.com/jetpack/compose) | Apache License 2.0 |
| AndroidX Lifecycle Runtime KTX | 2.8.7 | Copyright (c) The Android Open Source Project | [AndroidX Lifecycle release notes](https://developer.android.com/jetpack/androidx/releases/lifecycle) | Apache License 2.0 |
| AndroidX Lifecycle Runtime Compose | 2.8.7 | Copyright (c) The Android Open Source Project | [AndroidX Lifecycle release notes](https://developer.android.com/jetpack/androidx/releases/lifecycle) | Apache License 2.0 |
| AndroidX ExifInterface (`exifinterface`) | 1.4.2 | Copyright (c) The Android Open Source Project | [ExifInterface release notes](https://developer.android.com/jetpack/androidx/releases/exifinterface) | Apache License 2.0 |
| Kotlin standard library / Kotlin Gradle plugins | 2.0.21 | Copyright (c) JetBrains s.r.o. and Kotlin Programming Language contributors | [Kotlin license](https://kotlinlang.org/license.html) | Apache License 2.0 |
| Gradle Wrapper (repository build tooling; not packaged in the APK) | 8.10.2 | Copyright (c) Gradle Inc. and Gradle contributors | [Gradle license](https://github.com/gradle/gradle/blob/master/LICENSE) | Apache License 2.0 |

Apache License 2.0の全文はリポジトリの [`LICENSE`](LICENSE) およびアプリ内リソース `app/src/main/res/raw/apache_2_0.txt` に収録しています。ルートの [`NOTICE`](NOTICE) はリポジトリ向け通知、アプリ内ライセンス画面は `app/src/main/res/raw/third_party_notices.txt` とApacheライセンスリソースを表示します。アプリはルートのNOTICEやこのMarkdownを直接開くものではありません。AndroidX・Kotlinの依存はApache-2.0の範囲に限定し、Media3 Transformer/Effectを含めてGPL/LGPL、Adobe DNG SDK、Open Camera由来コードは採用していません。CameraX 1.5.2とMedia3 1.9.0はminSdk 23をサポートし、本アプリのminSdk 23を維持しています。推移依存の追加・更新時は、配布物に含まれる実際の依存グラフのライセンスを再確認し、本一覧とアプリ内表示を更新してください。

## 撮影音について

本アプリはシャッター音を無効化・抑止する設定や経路を提供しません。OSおよび端末が強制する撮影音動作を迂回しません。
