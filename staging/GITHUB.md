# GitHub App • Phase 6.2

Varsayılan ayar kapalıdır. Simülasyon hesabı bağlamaz. Yalnız aynı HTTPS alan adında çalışan SaaS arayüzü ve backend kullanın. Ücretsiz demoyu değiştirmeyin.

## GitHub ayarları

1. Developer settings → GitHub Apps altında ayrı bir deneme uygulaması kaydedin. İlk denemede yalnız kendi hesabınıza kurulabilsin. Homepage olarak staging kök URL'sini kullanın.
2. Callback URL tam olarak `https://<staging-host>/api/saas/github/callback` olmalı. Expire user authorization tokens açık, webhook ve device flow kapalı olsun. Kurulum sırasında otomatik OAuth başlatmayın.
3. Repository permissions altında Contents için Read and write ve zorunlu Metadata için Read-only kullanın. Actions, Workflows, Administration, kullanıcı ve kuruluş izinleri vermeyin. Uygulamayı Only select repositories ile yalnız boş olmayan, özel bir test deposuna kurun. Otomasyon, ücretli CI, deploy anahtarı ve gizli bilgi içermeyen depo kullanın.
4. Uygulama **Client ID** ve **Client secret** değerlerini kullanın. PAT, App ID ve özel imza anahtarı gerekmez.

## Sunucu

- Staging TLS, Basic Auth, davet ve posta kutusu için BETA.md adımlarını izleyin. Tarayıcı callback için aynı oturumu korumalı. HTTPS girişinde sorgu dizelerini ve Authorization başlığını loglamayın. Tek JVM veya oturum sabitleme kullanın. Oturumları diske kaydetmeyin.
- `STAGE_SECRETS` depo dışında 0700 dizin olmalı. `github-client-secret` dosyasını sır yöneticisinden yalnız API kullanıcısının (UID 10001) okuyabileceği şekilde bağlayın. `GH_STAGE_HOST` sadece DNS adı, `GH_APP_CLIENT_ID` uygulamanın Client ID değeri olmalı.
- `docker compose -f staging/compose.yaml -f staging/github-app.yaml config -q` ile doğrulayın. Sadece onaylı ortamda aynı komuttaki `config -q` yerine `up -d --build` kullanın. github.com ve api.github.com HTTPS çıkışına izin verin.
- Compose dışında SAAS_GITHUB_ENABLED=true, SAAS_GITHUB_CLIENT_ID, SAAS_GITHUB_CALLBACK ve sunucu sır deposundan SAAS_GITHUB_CLIENT_SECRET kullanılır. Compose son değeri configtree üzerinden saas.github.client-secret olarak bağlar. VITE değişkenlerine sır eklemeyin.

## Deneme ve kapatma

Editörden GitHub panelini açın. Bağlantı başlat → GitHub’da yetkilendir → sekmeyi kapat → Bağlantıyı kontrol et. State ve S256 PKCE iki dakika geçerlidir. GitHub kullanıcı tokenı yalnız sunucu oturumunda en fazla 15 dakika kullanılır. GitHub tarafındaki token süresi daha uzun olabilir (8 saat). Yenileme tokenı saklanmaz.

`owner/repo` girin. Önizleme yalnız özel, arşivlenmemiş, yazılabilir depoda varsayılan dalı ve proje yollarını okur. Metin dosyalarını ve olası sırları elle kontrol edin. Otomatik filtre her sırrı tanıyamaz. İptal edin ve dalın değişmediğini kontrol edin. Onaysız gerçek yazma testi yapmayın.

Onay verilirse ekleme ve güncellemeler tek commit olur. Silme, zorla güncelleme, dal korumasını aşma ve boş depoyu ilk kez başlatma desteklenmez. Üç dakikalık onay bir kez kullanılabilir. Belirsiz ağ sonucunda tekrar denemeden önce GitHub geçmişini kontrol edin.

Bağlantıyı kaldır aktif tokenı yerelden siler ve GitHub'da iptal etmeyi dener. Oturum kapanması GitHub yetkisini kaldırmaz. İptal hatasında veya tüm izinleri kaldırmak için GitHub Settings → Applications → Authorized GitHub Apps altında erişimi iptal edin. Installed GitHub Apps altında kurulumu kaldırın. Temel Compose dosyasıyla API'yi yeniden oluşturarak entegrasyonu kapatın.
