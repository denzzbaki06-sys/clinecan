# ClineCan • Kontrollü kapalı beta

Durum **gerçek kullanıcı deneyi bekleniyor**. Test verileri sentetiktir. Üretim hesabı, ödeme kartı, sağlayıcı anahtarı veya gerçek müşteri içeriği kullanmayın. Mevcut Mac ve ücretsiz yerel araçlar yeterlidir. Yalnızca moderatör komut çalıştırır.

## Mac kurulumu

1. Terminalde aşağıdaki komutlarla mimariyi, belleği ve boş alanı kontrol edin. Docker çalıştırmak için yeterli disk ve bellek bırakın. Homebrew varsa ve ücretsiz kullanım koşulları uygunsa mevcut Docker Desktop veya açık kaynak Colima kullanın. İkisini birlikte çalıştırmayın.

```bash
sw_vers
uname -m
sysctl -n machdep.cpu.brand_string
sysctl -n hw.memsize | awk '{print $1/1073741824 " GiB"}'
df -h "$HOME"
brew install jq openssl@3 python mkcert
export PATH="$(brew --prefix openssl@3)/bin:$PATH"
docker info
docker compose version
```

Docker yoksa ücretsiz alternatif için `brew install colima docker docker-compose`, ardından `colima start` çalıştırın. Compose eklentisi bulunamazsa `brew info docker-compose` içindeki cliPluginsExtraDirs yönergesini uygulayın. Yeni Terminal açıldığında OpenSSL PATH satırını tekrar çalıştırın.

2. Ayrı ve temiz bir dizinde pilot dalını alın. Bu, kendi çalışma kopyanızı değiştirmez. İlk kurulumda yalnızca bir defa init çalıştırın. Son sayı davetli sayısıdır (3, 4 veya 5).

```bash
git clone --branch phase7/private-beta https://github.com/denzzbaki06-sys/clinecan.git clinecan-pilot
cd clinecan-pilot
export STAGE_SECRETS="$HOME/.clinecan-pilot"
export COMPOSE_PROJECT_NAME=clinecan-pilot
staging/pilot.sh init 3
```

3. Yalnız Mac için localhost ve 127.0.0.1 yeterli. Fiziksel iPhone/iPad de test edilecekse aşağıdaki cihaz bölümünü önce okuyun ve aynı sertifikaya çevrimdışı ağdaki Mac IP adresini ekleyin. Güvenilen, yalnız bu pilot için oluşturulan yerel sertifika kullanın. Kök özel anahtarı hiç kimseyle paylaşmayın.

```bash
export CAROOT="$STAGE_SECRETS/pilot-ca"
mkdir -m 700 "$CAROOT"
mkcert -install
mkcert -cert-file "$STAGE_SECRETS/certificate.pem" -key-file "$STAGE_SECRETS/tls.key" localhost 127.0.0.1
staging/pilot.sh up
staging/pilot.sh check
docker compose -f staging/compose.yaml ps
```

İlk derleme imaj ve bağımlılık indirmek için internet gerektirir. Yalnız gateway üzerinde 127.0.0.1:8443 yayımlanmalı. Uygulama, posta kutusu ve veritabanı iç ağda kalır. Docker çalıştırma servisi yoktur. Harici SMTP, AI, GitHub ve ödeme katmanlarını eklemeyin. Sertifika uyarısını geçmeyin.

## İlk hesap ve davetler

1. Kurucu için Safari özel penceresinde https://localhost:8443 açın. Tarayıcı kimlik isteminde kullanıcı adı founder, parola ilk komutun çıktısıdır. İkinci komutun çıktısı uygulama davet kodudur. Ekran kaydı ve terminal paylaşımını kapatın.

```bash
staging/pilot.sh password founder
staging/pilot.sh invite founder
```

2. Yeni hesap oluştur bölümünde founder@example.invalid kullanın. Geçit parolasından farklı, benzersiz bir parola oluşturun. Kayıttan sonra aşağıdaki kodu alıp 15 dakika içinde arayüze girin.

```bash
staging/pilot.sh code founder
```

3. Doğrulamayı arayüzde tamamlayın. Yalnızca bu doğrulanmış hesap mevcutken aşağıdaki tek seferlik yetkilendirmeyi yapın. Oturum geçersiz olur. Tekrar girip ADMIN ve Satışlar sekmesini kontrol edin.

```bash
staging/pilot.sh founder
```

4. Davetlileri ayrı ayrı alın. Örnek guest1. Diğerlerinde adı ve adresi guest2, guest3 ve oluşturulduysa guest4, guest5 ile değiştirin. Her kişi yeni bir tarayıcı profili veya ayrı cihaz kullanmalı. Kişilere yalnız kendi erişim bilgilerini güvenli ve ayrı kanallarla iletin. Operatör dosyalarını paylaşmayın.

```bash
staging/pilot.sh password guest1
staging/pilot.sh invite guest1
```

Geçit adı guest1, kayıt adresi guest1@example.invalid. Davet 48 saat geçerli ve tek kullanımlıdır. Tekrar üretmek önceki kodu iptal eder. Katılımcı kendi şifresini oluşturduktan sonra moderatör yalnız o kişiye aşağıdaki doğrulama kodunu iletir. Mailpit dışarıya posta göndermez. Bu işlem gerçek e-posta sahipliğini kanıtlamaz.

```bash
staging/pilot.sh code guest1
```

Her kullanıcıda USER, üç deneme kredisi ve Simülasyon etiketi görülmeli. Satışlar görünmemeli. Ödeme kapalıdır. Birbirinin ardından yapılan oturumlarda ortak sınır 60 saniyede 20 POST ve 300 diğer istektir. 429 alınırsa bir dakika bekleyin. Kullanıcıları sırayla test edin.

## Cihaz ve test kayıtları

[Apple cihazları ve yerel model kontrol listesi](MANUAL-QA.md). Otomatik sonuçları manuel sonuç olarak işaretlemeyin.

## Kapatma

```bash
staging/pilot.sh check
staging/pilot.sh backup
staging/pilot.sh stop
```

Yedekler hassastır. FileVault korumalı Mac’te tutun. Stop verileri silmez. Sonraki oturumda aynı dizinde `staging/pilot.sh up` kullanın. Pilot bittiğinde yalnız bu pilotun CA güvenini `CAROOT="$HOME/.clinecan-pilot/pilot-ca" mkcert -uninstall` ile kaldırın. Davet bilgilerinin sızması, yetkisiz erişim veya bakiye farkı halinde testi durdurun.
