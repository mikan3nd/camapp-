# CameraX effects API integration notes

調査日: 2026-12-30

Google公式のCameraX 1.4資料では、`androidx.camera:camera-effects:1.4.1` と `CameraEffect` のリアルタイム効果パイプラインを案内している。CameraX 1.4ブログ: https://android-developers.googleblog.com/2024/12/whats-new-in-camerax-140-and-jetpack-compose-support.html

公式`OverlayEffect` APIは`OverlayEffect(int targets, int queueDepth, Handler handler, Consumer<Throwable> errorListener)`、`setOnDrawListener(Function<Frame, Boolean>)`、`close()`を提供する。`Frame`にはAndroid `Canvas`の`overlayCanvas`があり、描画されたレイヤーをカメラフレームへブレンドする。`PREVIEW` (1)、`VIDEO_CAPTURE` (2)、`IMAGE_CAPTURE` (4)のbitmask targetを指定する。API: https://developer.android.com/reference/androidx/camera/effects/OverlayEffect

`ProcessCameraProvider`の公式APIは`UseCaseGroup`によるeffect bindingを公開している。グループの各UseCaseとeffectを同一セッションでbindする。API: https://developer.android.com/reference/androidx/camera/lifecycle/ProcessCameraProvider

OverlayEffectはCanvasオーバーレイなので、色調曲線・LUTのピクセル処理ではない。今回ライブプレビュー／動画に乗せるのは控えめな色かぶり、粒子風Canvas描画、CCD日付表示等の軽いルックに限定し、フルLUT／シャドウリフト／ハイライトロールオフは静止画現像側で行う。これは実機で描画負荷と端末互換性の確認が必要。
