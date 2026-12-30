# Phase 6.4 • Sıfır bütçeli kapalı beta

## Güvenli oturum

- Mevcut bilgisayarda staging/compose.yaml ile BETA.md adımlarını izleyin. Yeni bulut kaynağı, tünel veya alan adı açmayın. Ücretli kota tüketebilecek sağlayıcı katmanlarını eklemeyin. OpenAI, GitHub App, iyzico ve harici SMTP anahtarlarını yüklemeyin.
- Geçit yalnız 127.0.0.1:8443 üzerinde çalışır. Erişimi mevcut güvenli özel ağla sınırlandırın veya oturumu aynı cihazda yürütün. Mailpit gelen kutusunu katılımcılara açmayın. Operatör yalnız ilgili katılımcının sentetik test hesabına ait kodu özel olarak iletsin. Gerçek kullanıcı verisi girmeyin.
- `staging/ops.sh invite tester@example.org` ile kişiye özel tek kullanımlık davet üretin. Kod 48 saat geçerlidir. Her denemede farklı adres kullanın. Üç deneme kredisi ve simülasyon etiketi görünmeli.
- Özel staging ödemeleri kapalı tutar. Satın alma simülasyonu yalnız ayrı, 127.0.0.1 adresine bağlı saas,local test sürecinde SAAS_PAYMENTS_MODE=mock ile çalışır. Bu süreci internete açmayın. Yerel CI tarayıcı senaryosu scripts/saas-smoke.py tarafından yürütülür. BETA_WIDTH değerleri 390, 820 ve 1440 ile tekrarlanabilir.
- Kullanıcı üstteki ? düğmesinden rehberi açar. Doğrulanmış kullanıcı hata ve öneri gönderebilir. Son 20 kayıt ve durumları görünür. Saatte en fazla beş farklı kayıt kabul edilir. Ekran görüntüsü, otomatik günlük veya proje içeriği aktarılmaz. Serbest metne gizli veri koymayın. Bilinen anahtar kalıplarının filtresi tam koruma sağlamaz.
- Yönetici Satışlar → Beta bildirimlerini yönet üzerinden kaydı Açık, İnceleniyor ve Çözüldü durumları arasında taşıyabilir. İçeriği yalnız gönderen ve yöneticiler görebilir. Hesap dışa aktarımı bildirimleri içerir. Hesap kapatma etkin veritabanındaki kayıtları siler. Yedekler için ayrı saklama süreleri geçerlidir.
- Önce tek bir pilot oturumda ZIP içeriğini, önizleme izolasyonunu, iki hesabın birbirinin bildirimlerini göremediğini, bakiye ve iade tutarlılığını kontrol edin. Yetki sızıntısı, beklenmeyen dış çağrı veya cüzdan farkında testi durdurun. Yönetici panelinden yeni iş ve siparişleri durdurun, dış ağ erişimini kesin ve hatayı inceleyin.
- Ticari açılış öncesinde gerçek sağlayıcı doğrulaması, ücretli üretim maliyet mutabakatı, teslimat ve iade takibi, bağımsız güvenlik incelemesi, KVKK/saklama süreçleri, üretim yükü ve kurtarma hedefleri gereklidir.

## MacBook için yerel model değerlendirmesi

Bunlar kısa bağlam ve tek kullanıcı için yaklaşık başlangıç önerileridir. Bu oturumda Mac donanımı veya model çalıştırılmadı. Mevcut OpenAI motoru değişmedi.

| Donanım | İlk deneme | Sınır |
|---|---|---|
| Apple Silicon 8 GB | Qwen2.5-Coder 1.5B Instruct Q4 | Tek dosya, kısa öneriler. Docker ve tarayıcı aynı anda belleği zorlar. |
| Apple Silicon 16 GB | Qwen2.5-Coder 7B Instruct Q4 | Küçük düzenlemeler. Önce 4K bağlam ve tek istek deneyin. |
| Apple Silicon 24–32 GB | Qwen2.5-Coder 14B Instruct Q4 | Çok dosyalı görevlerde daha fazla bellek payı. Uzun bağlamda KV önbelleğini ölçün. |
| Intel Mac | llama.cpp CPU ile 1.5B Q4 | MLX desteklenmez. Gecikme yüksek olabilir. |

Apple Silicon üzerinde MLX veya Metal destekli llama.cpp kullanılabilir. Ollama yerel çalıştırmayı kolaylaştırır. Yalnız yerel model kullanın, bulut yönlendirmesini kapatın ve dinleme adresini 127.0.0.1 ile sınırlayın. Ağırlıkların lisansını, sistem sürümünü ve boş disk alanını indirmeden önce kontrol edin. Donanım ve enerji tüketimi ayrıca değerlendirilmelidir.

ClineCan Responses API, ön token sayımı, model kimliği, kullanım ölçümü ve dosya doğrulaması bekler. OpenAI uyumlu sohbet uç noktası tek başına yeterli değildir. İlk değerlendirmeyi uygulama dışında sentetik girdilerle yapın. Aynı görevi 10 kez çalıştırıp süre, en yüksek bellek, kesilen çıktı, geçerli JSON, derleme ve test başarı oranını kaydedin. Yerel sonucu OpenAI kullanımı olarak faturalandırmayın.

## Kapasite sınırı

Mevcut güvenlik katmanında aynı sunucu örneğinin 60 saniyede 20 POST ve 300 diğer istek hakkı tüm kullanıcılar arasında paylaşılır. 429 durumunda Retry-After süresini bekleyin. Kişisel bildirim sınırı bundan bağımsızdır. İlk pilotları sırayla yürütün. Daha geniş beta öncesinde kullanıcı ve rota bazlı adil paylaşımı, toplam harcama ve kaynak korumasını da koruyarak tasarlayın. İş kuyruğunun eşzamanlılık testi HTTP kapasitesini ölçmez.
