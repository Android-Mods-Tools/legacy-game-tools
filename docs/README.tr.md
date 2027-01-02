# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · Türkçe · [Español](README.es.md)

**Gereksinimler:** Android 16 (API 36) veya üzerini çalıştıran root yetkili ARM64 cihaz ve Vector gibi `Xposed API 102` destekli bir framework.

Legacy Game Tools, D4DJ D4U ve SEKAI demo sürümlerinin güncel Android cihazlarda açılışta hemen çökmesi sorununu düzelten bir uyumluluk modülüdür. Düzeltme her oyun için ayrı ayrı açılabilir; SEKAI için can kaybı önleme ve bekleme kısaltma seçenekleri de bulunur.

## Desteklenen oyunlar

| Oyun | Desteklenen sürüm | Paket adı |
| --- | --- | --- |
| D4DJ D4U demosu | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| SEKAI demosu | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

Başlangıç düzeltmesi yalnızca bu demolardaki belirli `arm64-v8a` Unity motoru derlemelerine uygulanır; aynı adlı başka uygulamalar, tam sürümler veya farklı motor derlemeleri kapsam dışıdır.

Oyunu kurmadan önce bile Legacy Game Tools içinde ayarları kaydedebilirsiniz; oyun framework'te seçiliyse kurulum sonrası ilk açılıştan itibaren geçerli olur.

## Temel özellikler

### Başlangıç uyumluluk düzeltmesi (her iki oyun)

Eski Unity sürümlerinde bellek izleme tablosu, güncel Android'de bellek tahsisleri geniş adres aralıklarına yayıldığında dolup çökebilir. Modül yalnızca özgün tabloya sığmayan adresleri yardımcı olarak izler; gerçek bellek ayırma ve serbest bırakma işlemlerini oyun sürdürür.

### SEKAI demo seçenekleri

Bu özellikler **1.0.0 / code 200005** sürümünde **Uyumluluk düzeltmesini etkinleştir** açıkken çalışır ve bir sonraki oyun süreci açılışında geçerli olur:

- **[İki karakterli alfanümerik BPM kimlikleri](sekai-bpm.md)** başlangıç düzeltmesiyle birlikte otomatik desteklenir; BPM değerlerini, nota zamanlamasını veya sesi değiştirmeden `0A` ve `ZZ` gibi kimliklerin okunmasını sağlar.
- **Canlı performansta can kaybını önle** (varsayılan açık) yalnızca can düşüşünü engeller; kaçırma (miss) yargılarını, puanı, komboyu ve can yenilenmesini korur. Şarkıyı bitirip sonuç ekranına ulaşma fiziksel cihazda henüz doğrulanmamıştır. [Can kaybı önleme ayrıntıları](sekai-life.md)

**[Başlık ekranı ve performans başlangıcı beklemelerini kısaltma](sekai-flow.md)** bağımsız iki anahtarla kontrol edilir (ikisi de varsayılan açık); veri yükleme, kimlik doğrulama ile müzik ve nota senkronizasyonu korunur:

- **Başlık sesini atlamak için dokun**, ses klibi sıradayken veya çalarken dokunarak bitmesini beklemeden devam etmenizi sağlar.
- **Performans yükleme beyaz geçişini kısalt**, beyaz solma öncesi gecikmeyi kaldırırken solma süresini ve parçacık efektlerini korur; solo modda ses hazır olunca hem solmanın hem oyunun kendi geçişinin bittiğini doğrulayıp sonraki karede 6 saniyelik sabit beklemeyi sonlandırır (doğrulanamazsa normal ~6 saniye beklenir).

### Uygulama kontrolleri, görünüm ve lisanslar

- Her oyun kartından kurulum öncesi ayar yapabilir, son açılışta düzeltmenin etkin olup olmadığını görebilir ve kurulu oyunu **Oyunu aç** ile başlatabilirsiniz.
- Material 3 arayüzünde **Material You (Dynamic Color)** açıldığında duvar kağıdı renkleri kullanılır (kapalıysa veya desteklenmiyorsa standart mavi tema).
- Tam ekran **Açık kaynak lisansları** görünümü uygulama ve bileşenlerin lisans/bildirimlerini ad, lisans veya kimliğe göre arayıp kopyalamanıza olanak tanır.

## Desteklenen diller

Uygulama 10 dilin tamamını destekler ve Android 13+ işletim sisteminin uygulama bazlı dil ayarlarıyla (`android:localeConfig`) uyumludur:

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

## Güvenlik ve performans

### Çökme koruması (CrashGuard)

Düzeltme kapalıyken yaşanan çökmeler sayılmaz. Açıkken bir oyun art arda üç kez normal başlangıcı tamamlayamazsa CrashGuard bir sonraki açılıştan itibaren o oyunun uyumluluk hook'larını otomatik duraklatır. `ApplicationExitInfo` kontrolüyle normal süreç kapanışları yanlışlıkla çökme sayılmaz ve önceki açılıştan 10 dakikadan fazla geçmişse eski başarısızlıklar dahil edilmez.

Uygulamada **Çökme koruması tarafından duraklatıldı** görünürse o oyun için **Çökme korumasını sıfırla** seçeneğini onaylayın; hook'lar sonraki açılışta yeniden etkinleşir. Modül, oyun veya OS derlemesi güncellendiğinde de otomatik sıfırlanır.

### Dinamik hook keşfi ve önbellekleme

Unity pencere odağı işleyicisinin arka plan taraması yalnızca SEKAI'de **Başlık sesini atlamak için dokun** açıkken yapılır ve oyun APK'sı, modül sürümü ve OS derlemesine göre önbelleğe alınır.

### Açılış sonrası ilk kilit açma

Ayar veya önbellek kullanan hook'lar başlatılmadan önce [açılış sonrası ilk kilit açmayı](first-unlock.md) bekler; Android'in kilit açma olayı kullanıldığından yoklama veya kalıcı servis gerekmez ve sonraki kilitlenmelerde tekrarlanmaz.

### Boyut optimizasyonu ve hot reload

Yayın derlemeleri oyun sürecindeki DEX bellek kullanımını azaltmak için R8 kullanır, yalnızca `arm64-v8a` yerel kütüphanelerini içerir ve yalnızca desteklenen 10 dili (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`) korur.

Oyun yerel uyumluluk kütüphanesini yükledikten sonra modül hot reload'u reddeder; güncellemeyi uygulamak için oyunu tamamen kapatıp yeniden açın.

## Kurulum ve kullanım

1. [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) veya [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) üzerinden imzalı yayın APK'sını kurun.
2. Root yetkili cihazınızda Vector veya `Xposed API 102` destekli bir framework'te Legacy Game Tools'u etkinleştirin ve yalnızca yukarıdaki iki demoyu seçin (SystemUI veya sistem framework'ü gerekmez).
3. Legacy Game Tools içinde hedef oyun için **Uyumluluk düzeltmesini etkinleştir** seçeneğinin açık olduğundan emin olun ve gerekirse SEKAI seçeneklerini ayarlayın.
4. Oyun açıksa tamamen kapatıp yeniden açın. Oyun APK'sını veya kayıtlı verileri değiştirmeniz ya da cihazı yeniden başlatmanız gerekmez.

**Devre dışı bırakmak için** o oyunda **Uyumluluk düzeltmesini etkinleştir** anahtarını kapatın veya framework'te modülü kapatıp oyunu yeniden başlatın; oyun verilerini silmeniz gerekmez.

## Doğrulama ve sınırlamalar

Her iki demonun çevrimiçi hizmetleri sona ermiştir. Modül sunucu bağlantısını geri getirmez ve oyun verisi dağıtmaz; ağ bekleme ekranından sonraki ilerleme ve tam işlevsellik garanti edilmez.

**Android 17 çalıştıran Galaxy S26 Ultra** üzerinde doğrulanan davranış:

| Oyun | Doğrulanan davranış |
| --- | --- |
| D4DJ D4U | Ağ bekleme ekranına (Connecting…) ulaşıldı. |
| SEKAI | Açılış uyarısı görüntülendi; başlık sesi sırasında dokunarak canlı menüye geçildi ve beyaz geçiş sonrası canlı oturum başladı. [Cihaz test notları](sekai-flow-validation.md) |

Diğer OS sürümleri ve cihazlar doğrulanmamıştır. Legacy Game Tools resmi olmayan bir uyumluluk modülüdür ve oyun hak sahipleriyle ilgisi yoktur.

## Lisans ve ilgili belgeler

Legacy Game Tools [MIT License](../LICENSE) ile dağıtılır; oyun ikili dosyalarını, görselleri, sesleri veya Unity kütüphanelerini içermez.

### Geliştirici belgeleri

- [Başlangıç çökmesi analizi ve uygulama](development.md)
- [Derleme ortamı](build-environment.md)
- [İmzalama ve yayın süreci](releasing.md)
- [CPU/bellek optimizasyonları ve test kapsamı](efficiency.md)

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
