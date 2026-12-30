# Phase 6.3 • Bildirimler

## Güvenli varsayılanlar

Ücretsiz genel demoda SaaS modülü çalışmaz. Yerel SMTP adresi 127.0.0.1:1025, özel staging adresi mailbox:1025 (Mailpit). Bu ortamlarda dışarıya posta iletmeyin. Testlerde yalnız sentetik hesap kullanın. Üretim yedeğini dış SMTP kullanan test veritabanına yüklemeyin.

Doğrulama ve sıfırlama kodu 15 dakika geçerli ve tek kullanımlıktır. Hesap ve amaç başına 60 saniye aralık, son bir saatte 5 deneme ve sistem genelinde dakikada 60 deneme sınırı vardır. Yeni kod eskisini geçersiz kılar. Başarılı sıfırlama eski oturumları kapatır. Güvenlik iletileri kapatılamaz. Profil → Bildirimler altından e-posta dili ve satın alma/iade tercihleri yönetilir.

Kredi işlemleri ve bildirim kuyruğu aynı veritabanı işleminde kaydedilir. SMTP bağlantısı işlem dışında kurulur. Her ödeme olayı yalnız bir bildirim oluşturur. Kullanıcının mesaj almayı kapatması veya hesabını silmesi bekleyen ödeme bildirimlerini atlar. Ödeme şablonları yalnız mevcut simülasyon ve sandbox içindir.

## İşletim

Yönetici panelindeki sistem izleme alanı başarısız ve sonucu belirsiz denemelerin toplamını gösterir. Yönetici oturumu ile GET /api/saas/admin/notifications tür ve durum bazında sayı verir. Kayıtlar 30 gün sonra temizlenir. QUEUED bekliyor, SENDING deneniyor, SKIPPED atlandı, ACCEPTED SMTP sunucusu kabul etti. FAILED gönderim hatasıdır. Kesilen SENDING denemeleri saatlik taramada 10 dakika dolduğunda UNKNOWN olur. Çift gönderimi önlemek için otomatik tekrar yoktur. Önce sağlayıcı kayıtlarını kontrol edin. Kod hatasında kullanıcı 60 saniye sonra yeniden isteyebilir. SMTP kabulü, alıcının gelen kutusuna teslim garantisi vermez. Sonradan dönen mesaj ve spam şikâyeti için sağlayıcı panelini kontrol edin.

## Ücretsiz seçenekler

- [Mailpit](https://mailpit.axllent.org/) yerel geliştirme için ücretsizdir. İnternete açmayın.
- [Brevo](https://www.brevo.com/pricing/) ücretsiz planın güncel işlem e-postası hakkını doğrulayın. SMTP & API bölümünden SMTP kullanıcı bilgisi ve SMTP anahtarı oluşturun. Sunucu smtp-relay.brevo.com.
- [Resend](https://resend.com/pricing) ücretsiz planın güncel alıcı ve alan adı sınırlarını kontrol edin. SMTP kullanıcı adı resend, parola sınırlı gönderim anahtarı, sunucu smtp.resend.com.

Dış sağlayıcılar için mevcut alan adı ve DNS yönetimi gerekebilir. Ücretsiz kota veya şartlar değişebilir. Ücretli plana geçiş, otomatik yükleme veya aşım ücreti açmayın. Sağlayıcıda sert ücretsiz kota olmadan dış testi başlatmayın.

## Yalnız açık onaydan sonra

1. Ayrı staging hesabında gönderici alt alanını doğrulayın. Sağlayıcının DKIM, SPF ve gerekiyorsa return-path kayıtlarını ekleyin. İkinci SPF kaydı açmayın. DMARC hizalamasını kontrol edin.
2. Yalnız test alıcıları bulunan temiz, erişim kontrollü ortam ve boş kuyruk kullanın. Dışarı çıkışı ilgili SMTP sunucusunun 587 portuyla sınırlayın. Günlük ücretsiz kotayı sağlayıcı tarafında doğrulayın.
3. SMTP_HOST ve SMTP_FROM değerlerini ayarlayın. STAGE_SECRETS depo dışında 0700 dizin olmalı. smtp-user ve smtp-password dosyalarını sır yöneticisinden yalnız API konteyneri UID 10001 okuyacak şekilde bağlayın. Parolayı Git, Vercel, sohbet ve uygulama kayıtlarından uzak tutun.
4. `docker compose -f staging/compose.yaml -f staging/smtp.yaml config -q` yapılandırmayı kontrol eder. Ayrı SMTP katmanı SAAS_MAIL_EXTERNAL=true, kimlik doğrulama, STARTTLS zorunluluğu ve sunucu adı denetimini açar. Onaydan sonra aynı komutta config -q yerine up -d --build kullanın.
5. Tek izinli alıcıya gönderimi ve başlıklarda SPF/DKIM/DMARC sonuçlarını doğrulayın. Sorun halinde dış çıkışı kesin, anahtarı iptal edin ve yalnız temel Compose dosyasıyla API'yi yeniden oluşturun. TLS kontrolünü devre dışı bırakmayın.
