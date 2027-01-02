# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

日本語 · [English](README.en.md) · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

**動作要件**　ARM64 版 Android 16（API 36）以降、root 環境、Vector などの `Xposed API 102` 対応フレームワーク

Legacy Game Tools は、グルミクD4U とセカイの体験版が現在の Android で起動直後にクラッシュする問題を修正する互換モジュールです。ゲームごとに有効にでき、セカイではライフや待ち時間も設定できます。

## 対応するゲーム

| ゲーム | 対応バージョン | パッケージ名 |
| --- | --- | --- |
| グルミクD4U（体験版） | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| セカイ（体験版） | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

起動互換修正は、上記の体験版に含まれる特定の `arm64-v8a` 版 Unity エンジンにのみ適用します。同じゲーム名の別アプリ、製品版、エンジンのビルドが異なる版は対象外です。

ゲームのインストール前でも、Legacy Game Tools で設定を保存できます。フレームワークで対象ゲームを選択しておけば、インストール後の初回起動から設定が反映されます。

## 主な機能

### 起動互換修正（共通）

古い Unity のメモリ追跡処理は、現在の Android でメモリが分散して配置されると、追跡表の空きがなくなってクラッシュすることがあります。モジュールは元の表に収まらないアドレスだけを補助的に記録します。実際のメモリ確保・解放はゲーム本体が行います。

### セカイ体験版向けオプション

以下の機能は **1.0.0 / code 200005** で「起動互換修正を使う」が ON のときだけ有効です。セカイのカードで設定を変更すると、次にゲームのプロセスが起動したときに反映されます。

- **[英数字 2 桁の BPM ID の読み込み](docs/sekai-bpm.md)** は起動互換修正と連動します。`0A` や `ZZ` などの ID を読み取れるようにし、BPM 値・ノーツの時刻・音声は変更しません。
- **「ライブ中のライフ減少を防ぐ」**（初期状態は ON）は、ライフの減算だけを抑えます。ミス判定・スコア・コンボ・回復はそのままです。ライブ完走とリザルト画面への到達は実機で未確認です。[ライフ減少抑制の詳細](docs/sekai-life.md)

**[タイトルとライブ開始の待ち時間短縮](docs/sekai-flow.md)** には、個別に切り替えられる 2 つの設定があります。どちらも初期状態は ON です。データの読み込み・認証・曲とノーツの同期処理は維持します。

- **「タップでタイトルコールをスキップ」** を使うと、タイトルコールの再生待ちや再生中にタップして、音声の終了を待たずに先へ進めます。
- **「ライブ開始の白い遷移を短縮」** は、白いフェードが始まるまでの待ち時間を省きます。フェードの長さと粒子演出はそのままです。ソロライブでは音声準備後、フェードとゲーム本来の遷移表示の両方が終了したことを確認し、次のフレームで 6 秒の固定待機を切り上げます。完了を確認できない場合は従来どおり約 6 秒待ちます。

### アプリの画面・外観・ライセンス

- ゲームごとのカードで、インストール前に設定を済ませたり、前回の起動時に互換修正が有効だったかを確認したりできます。インストール済みのゲームは「ゲームを開く」から起動できます。
- Material 3 の設定画面で **Material You（Dynamic Color）** を ON にすると、壁紙の色に合わせたテーマになります。OFF の場合や非対応端末では標準のブルーテーマを使います。
- 全画面の **「オープンソースライセンス」** では、このアプリと各コンポーネントのライセンスや帰属表示を確認できます。名前・ライセンス・ID で検索でき、表示中の本文や通知をコピーできます。

## 対応言語

アプリは全 10 言語に対応しています。Android 13 以降の OS「アプリの言語」設定（`android:localeConfig`）からアプリ単体の表示言語を切り替えられます。

- 日本語（`ja`）
- English（`en`）
- 한국어（`ko`）
- 简体中文（`zh-CN`）
- 繁體中文（`zh-TW`）
- Русский（`ru`）
- Português (Brasil)（`pt-BR`）
- Bahasa Indonesia（`id`）
- Türkçe（`tr`）
- Español（`es`）

## 安全性とパフォーマンス設計

### クラッシュ保護（CrashGuard）

互換修正を OFF にしている間のクラッシュは数えません。互換修正が ON のときにクラッシュなどで正常な起動を 3 回連続で確認できないと、次回起動からそのゲームの互換フックを自動で一時停止します。`ApplicationExitInfo` により通常のプロセス終了を誤検知しないよう判定し、前の起動から 10 分を超えていれば、それまでの失敗は含めません。

アプリに「クラッシュ保護により一時停止中」と表示されたら、そのゲームの **「クラッシュ保護を解除」** を選んで確定します。次にゲームを起動すると互換フックが再び有効になります。モジュール・ゲーム・OS ビルドのいずれかが更新された場合も自動で解除されます。

### フック先の動的解析とキャッシュ

セカイの「タップでタイトルコールをスキップ」が ON のときだけ、Unity がフォーカス変更を受け取る処理をバックグラウンドで特定します。ゲームの APK、モジュールのバージョン、OS ビルドごとに結果を保存し、有効なキャッシュがある間は再解析しません。

### 端末起動後の初回ロック解除

設定やキャッシュを使うフックは、[初回ロック解除](docs/first-unlock.md)を待ってから初期化します。Android の解除通知を利用するため、ポーリングや常駐サービスは不要です。その後の通常の再ロックで初期化を繰り返すこともありません。

### 軽量化とホットリロード

リリース版は R8 でコードを最適化し、対象ゲームのプロセスで DEX が使うメモリを抑えます。さらに、ネイティブライブラリを `arm64-v8a` に、言語リソースを対応 10 言語（`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`）に限定して APK を小さくしています。

ゲームが互換修正のネイティブライブラリを読み込んだ後は、ホットリロードを見送ります。更新を反映するには、ゲームを完全に終了してから開き直してください。

## インストールと使い方

1. [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) または [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) から署名済みのリリース APK をインストールします。Android Mods Manager では安定版の更新確認とインストールができます。
2. root 環境で Vector などの `Xposed API 102` 対応フレームワークを開き、Legacy Game Tools を有効にします。対象には上記の体験版 2 本だけを選択します。SystemUI やシステムフレームワークは不要です。
3. Legacy Game Tools で対象ゲームの **「起動互換修正を使う」** が ON になっていることを確認します。セカイでは必要に応じて各オプションも設定します。
4. ゲームが起動中なら、完全に終了してから開き直します。ゲームの APK や保存データの変更、端末の再起動は不要です。

**無効にするには**、対象ゲームの「起動互換修正を使う」を OFF にします。モジュール全体を無効にする場合は、フレームワーク側で OFF にします。どちらの場合もゲームを起動し直すと、起動処理とセカイの各機能が元の動作に戻ります。ゲームデータの削除は不要です。

## 動作確認範囲と制限事項

両体験版のオンラインサービスは終了しています。本モジュールはサーバー接続を復旧せず、ゲームデータも配布しません。通信待ち以降の進行やゲーム全体の動作は保証できません。

**Android 17 / Galaxy S26 Ultra** での実機確認範囲は以下のとおりです。

| ゲーム | 確認した動作 |
| --- | --- |
| グルミクD4U | 通信待ち画面（Connecting…）までの起動 |
| セカイ | 起動後の注意書きの表示、再生中のタイトルコールをタップしてライブメニューへ移動、白い遷移後のライブ開始。[実機検証記録](docs/sekai-flow-validation.md) |

他の OS バージョン・端末での動作は未確認です。Legacy Game Tools は非公式の互換モジュールで、各ゲームの権利者とは関係ありません。

## ライセンス・関連ドキュメント

Legacy Game Tools は [MIT ライセンス](LICENSE) で配布しています。ゲーム本体・ゲームの画像や音声・Unity ライブラリは同梱していません。

### 開発者向け資料

- [起動クラッシュの原因と互換修正の実装](docs/development.md)
- [ビルド環境](docs/build-environment.md)
- [署名とリリース手順](docs/releasing.md)
- [CPU・メモリ効率と検証範囲](docs/efficiency.md)

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
