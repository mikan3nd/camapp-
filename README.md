# 余白カメラ (Yohaku Camera)

Android向けの、過剰な加工に頼らない自然な撮影を目指すカメラアプリです。添付された「Android向け次世代カメラアプリ開発計画書」に基づき、まず端末差への安全なフォールバックを重視するPhase 1の土台を実装しています。

## 現在のMVP

- CameraXによる背面／前面カメラのプレビューとJPEG撮影
- タップ位置へのAF/AEメータリング、ピンチズーム、露出補正
- オート／オン／オフのフラッシュ、3秒／10秒セルフタイマー
- 三分割構図グリッド、端末センサーによる水平器
- 撮影画像をMediaStoreのPictures/YohakuCameraへ保存（Android 10以降はScoped Storage）
- 撮影後の画像を標準ビューアで開く
- 設定画面から第三者ライブラリの帰属情報とApache License 2.0全文を確認

この環境にはAndroid SDKがないため、実機撮影・Android APKビルドは未検証です。対応しないCameraX機能やカメラが利用できない端末では撮影操作を安全に停止し、アプリのクラッシュを避けます。

「NO APP FILTER」はアプリ側でフィルターを後付けしない意味です。端末メーカーのISP処理、シーン最適化、輪郭強調、美肌処理をCameraXから無効化する制御はまだ実装しておらず、センサー出力の「完全なナチュラル画質」を保証するものではありません。

## 未実装（次段階）

動画／2秒ログ、Dual Capture、RAW/DNG、マニュアルISO・シャッター速度・MF、OpenCV解析、編集・LUT・ウォーターマーク合成、詳細なEXIF編集、ウィジェット、SDカード選択などはこのMVPには未実装です。UI上で提供済み機能のようには表示していません。端末能力判定・Media3/Oboe/OpenCV統合を含め、段階的に追加してください。

## 開発環境とビルド

- Android StudioまたはAndroid SDK (API 35)
- JDK 17以上
- Gradle Wrapper 8.10.2（AGP 8.7.3）

```sh
./gradlew assembleDebug
```

初回ビルドではGoogle Maven / Maven CentralからGradleおよびAndroidX依存を取得します。実機での撮影はカメラ権限を許可してください。マイク・位置情報・連絡先・クラウドへの送信権限は要求しません。

## OSSとコンプライアンス

第三者依存の著作権・ライセンス・バージョンは [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) に記載し、アプリ内ライセンス画面にも表示します。Apache License 2.0全文は [`LICENSE`](LICENSE) を参照してください。GPL/LGPL系や制約付き独自ライセンスは追加しない方針です。新しい依存を導入する場合は、推移依存も含めたライセンス確認とクレジット更新を先に行ってください。

シャッター音を消す・抑止する機能は実装しません。端末OS／地域仕様の撮影音制御を迂回しない設計です。
