# Phase 7 • Manuel test protokolü

**Bekliyor.** İlk kurucu ve 3–5 davetli bu listeyi kendileri uygulamalı. Davetli kodları, doğrulama mesajları, parola, gerçek ad ve ekran kaydı paylaşmayın. Yalnız sentetik içerik kullanın. Kurulum için [PILOT.md](PILOT.md).

## iPhone ve iPad erişimi

Varsayılan localhost bağlantısı yalnız Mac üzerinde çalışır. iPhone ve iPad üzerinde localhost cihazın kendisidir. Aşağıdaki yöntem yalnızca fiziksel olarak internetten ayrılmış, güvenilen cihazlara özel bir Wi-Fi ağında, moderatör gözetiminde kullanılmalıdır. Böyle bir ağ yoksa fiziksel cihaz testini beklemeye alın. Genel Wi-Fi, mobil erişim noktası, port yönlendirme, kalıcı paylaşım veya dış tünel kullanmayın.

1. İnternete bağlı kurulum sırasında Mac üzerinde `brew install socat` ve Mac kurulumunu tamamlayın. Sonra test yönlendiricisinin WAN kablosunu çıkarın. Mac’te diğer ağları, VPN’i ve İnternet Paylaşımı’nı kapatın. Mobil cihazlarda uçak modunu açıp yalnız izole Wi-Fi ağını açın. Yeni paket indirmeyin.
2. Mac’in Wi-Fi ayarlarından özel IPv4 adresini bulun. Aşağıdaki örneği kendi adresinizle değiştirin. Yalnız Mac ve test cihazı aynı yerel ağdayken devam edin. Mac üzerinde pilot klasöründe çalıştırın. Sertifika değiştirmeden önce gateway durdurulur, sonrasında yalnız bu konteyner yeniden oluşturulur.

```bash
export STAGE_SECRETS="$HOME/.clinecan-pilot"
export COMPOSE_PROJECT_NAME=clinecan-pilot
export CAROOT="$STAGE_SECRETS/pilot-ca"
export MAC_IP=192.168.50.2
docker compose -f staging/compose.yaml stop gateway
mkcert -cert-file "$STAGE_SECRETS/certificate.pem" -key-file "$STAGE_SECRETS/tls.key" localhost 127.0.0.1 "$MAC_IP"
docker compose -f staging/compose.yaml up -d --no-build --no-deps --force-recreate gateway
staging/pilot.sh check
openssl x509 -in "$CAROOT/rootCA.pem" -outform der -out "$STAGE_SECRETS/pilot.cer"
openssl x509 -in "$CAROOT/rootCA.pem" -noout -fingerprint -sha256
```

3. Yalnız kontrollü test cihazında ve sahibinin onayıyla sadece pilot.cer dosyasını yerel olarak aktarın. Özel anahtarı aktarmayın. Sertifika parmak izini doğrulayın. Ayarlar → Genel → VPN ve Aygıt Yönetimi üzerinden sertifika profilini yükleyin. Genel → Hakkında → Sertifika Güven Ayarları altında yalnız pilot sertifikasına geçici güven verin. Bu kök, güvenildiği sürece diğer siteler için de geçerli sertifika imzalayabilir. Güvenilmeyen veya yönetilen cihazda bu adımı atlayıp testi beklemeye alın.
4. Yalnız bir test cihazının IP adresine izin verin. Aşağıdaki örnekte iki adres de değiştirilmelidir. Mac’in komut penceresi açık kaldığı sürece yalnız HTTPS geçidi paylaşılır. Docker soketi, API, veritabanı ve posta kutusu paylaşılmaz.

```bash
export DEVICE_IP=192.168.50.3
socat "TCP4-LISTEN:9443,bind=$MAC_IP,range=$DEVICE_IP/32,reuseaddr,fork" TCP4:127.0.0.1:8443
```

5. Safari’de örneğin https://192.168.50.2:9443 açın. Sertifika uyarısında durun. Cihaz değiştirirken Ctrl+C ile bağlantıyı kapatıp DEVICE_IP değerini değiştirin. Oturumdan sonra Ctrl+C kullanın, özel sekmeleri kapatın ve pilot profilini kaldırın. Mac’te `lsof -nP -iTCP:9443 -sTCP:LISTEN` çıktısı boş olmadan interneti yeniden bağlamayın.

## Her katılımcı için ortak akış

- [ ] Ayrı tarayıcı profili, kişisel geçit parolası ve tek kullanımlık davetle kayıt ol. Kodu girip e-postayı doğrula.
- [ ] Başlangıç bakiyesini ve cüzdan geçmişini kaydet. Simülasyon ve kapalı ödeme durumunu kontrol et. Kart bilgisi girme.
- [ ] ? rehberini aç. Frontend ve ekonomik modeli seç. Görev listesi örneği iste. Tahmini ve en yüksek kredi değerlerini kaydet. Bir defa üret.
- [ ] Cüzdan kesintisi ve iade toplamını karşılaştır. Aynı proje için çift kesinti olmamalı.
- [ ] Projeyi aç. src/App.tsx içindeki görünen başlığı değiştir. Kaydet, önizle, yenile ve tekrar aç. Önceki sürüme dönüp yeniden düzenle.
- [ ] ZIP indir. Arşivde değiştirdiğin başlığı ve dosya yollarını doğrula. Üretilen kodu veya paket yükleyiciyi cihazda çalıştırma.
- [ ] ? → Hata bildir veya öneri paylaş üzerinden bir kayıt aç. Beklenen sonuç ve gerçekte olanı yaz. Kullanıcının diğer hesapların kayıtlarını ve projelerini göremediğini kontrol et.
- [ ] Kurucu Satışlar → Beta bildirimlerini yönet altında kaydı İnceleniyor durumuna alsın. Düzeltme doğrulanmadan Çözüldü seçmesin. Kullanıcı listeyi yenileyip durumu kontrol etsin.
- [ ] Çıkış yap. Geri tuşuyla özel verilerin görünmediğini kontrol et. Aynı tarayıcıda test hesabını değiştirmeden önce tüm özel pencereleri kapat.

## Cihaza özel kontroller

| Cihaz | Manuel olarak denenecekler | Sonuç |
|---|---|---|
| MacBook | Safari ve mevcutsa Chromium, klavye ile gezinme, Escape ile rehberi kapatma, yeniden boyutlandırma, ZIP açma | Bekliyor |
| iPhone | Safari, dikey ve yatay, klavye açılınca alanların görünürlüğü, dokunarak düzenleme, Dosyalar → İndirilenler | Bekliyor |
| iPad | Safari, yatay ve dikey, bölünmüş ekran, dokunma ve varsa fiziksel klavye, önizleme kaydırma ve ZIP | Bekliyor |

## Manuel sonuç formu

Her test için ayrı satır kullanın. Ham formu herkese açık depoya yüklemeyin. “Geçti”, “Hata” veya “Bekliyor” yazın.

| Takma ad | Tarih, sürüm | Cihaz, OS, tarayıcı | Adım | Beklenen ve gözlenen | Sonuç | Bildirim no |
|---|---|---|---|---|---|---|
| founder | | | | | Bekliyor | |
| guest1 | | | | | Bekliyor | |
| guest2 | | | | | Bekliyor | |
| guest3 | | | | | Bekliyor | |

4–5 kişi varsa iki satır daha ekleyin. En az üç gerçek davetli, kurucu ve üç cihaz sınıfı denenmeden, yetki veya bakiye sorunları kapatılmadan pilot tamamlanmış sayılmaz.

## Ayrı MacBook yerel AI denemesi

Mac komutlarıyla belleği, mimariyi ve boş alanı kontrol edin. Apple Silicon için arm64 beklenir. Rosetta altında `sysctl -n hw.optional.arm64` ile doğrulayın. 8 GB için 1.5B, 16 GB ve üstünde önce 1.5B ardından isteğe bağlı 7B deneyin. Intel Mac'te CPU hızını ve mevcut macOS desteğini kontrol edin. Bellek baskısında veya diskte model boyutuna ek yeterli alan yoksa çalıştırmayın.

Pilot ve mobil geçidi durdurduktan sonra yalnız mevcut internet bağlantınızla açık kaynak Ollama ve yerel model ağırlıklarını indirin. Lisans ve indirme boyutunu kontrol edin. Bulut modeli, API anahtarı ve abonelik gerekmez. Terminal 1:

```bash
staging/pilot.sh stop
brew install ollama
OLLAMA_HOST=127.0.0.1:11434 OLLAMA_NO_CLOUD=1 ollama serve
```

Terminal 2:

```bash
export OLLAMA_HOST=127.0.0.1:11434
lsof -nP -iTCP:11434 -sTCP:LISTEN
ollama pull qwen2.5-coder:1.5b
ollama show qwen2.5-coder:1.5b
```

Yalnız 127.0.0.1 dinlenmeli. İndirmeden sonra interneti ayırın. Yerel denemeyi sentetik veriyle yapın.

```bash
time ollama run qwen2.5-coder:1.5b 'Tek bir HTML dosyasında basit görev listesi örneği yaz.'
ollama ps
ollama stop qwen2.5-coder:1.5b
```

İlk terminalde Ctrl+C kullanın. Süreyi, Etkinlik Monitörü bellek baskısını ve çıktının tamamlanıp tamamlanmadığını not edin. Bu bağımsız deneme ClineCan’e model bağlamaz ve kredi kullanmaz.
