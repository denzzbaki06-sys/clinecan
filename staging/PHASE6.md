# Phase 6 · Davetli beta kontrol listesi

Bu belge bir hazırlık planıdır. Ödeme, harici e-posta, GitHub yetkilendirmesi ve model çağrıları için ayrı onay alın. Ücretsiz demo ayrı derlenir. Staging ayarlarını Render Free servisine taşımayın.

## Açılış koşulları

- [ ] [Staging rehberini](BETA.md) uygulayın. Sadece loopback TLS, operatör parolası, davetle üyelik ve e-posta doğrulaması açık olsun. Yeni kurulumda AI simulation ve ödeme disabled olmalı.
- [ ] V9 öncesi `staging/ops.sh backup` ile yedek alın. `staging/ops.sh restore-test /güvenli/yol.dump` ile ayrı veritabanına geri yükleyin. Hesap, cüzdan, sürüm ve ödeme toplamlarını karşılaştırın. Şifreli, erişimi kısıtlı yedek ve silme günlüğü olmadan beta büyütülmemeli.
- [ ] Önce sentetik verilerle bir davet gönderin. Aynı daveti ikinci kez ve farklı e-posta ile reddedin. İki kullanıcının birbirinin proje, aday, arşiv ve sürüm verilerine erişemediğini doğrulayın.
- [ ] Hesap dışa aktarımını kontrol edin. JSON dosyası kişisel veri ve kod içerir. Şifre, sıfırlama kodu, ödeme tokenı ve sağlayıcı anahtarları bulunmamalı.
- [ ] Yalnız test hesaplarında yanlış parola, proje silme, hesap kapatma ve geçersizleşen oturumları sınayın. Ayrı adaylar da ayrı projedir. Hesap kapatma kredilere erişimi sonlandırır. Yönetici hesabı, borç veya açık işlemler kapanışı engeller. Mali kayıtlar için kimliksizleştirilmiş satırlar tutulur. Yedekleri süre sonunda silin. Geri yüklemeden sonra silme taleplerini tekrar uygulamadan trafiği açmayın.
- [ ] 50 aktif proje ve 64 MiB dosya/sürüm sınırına yaklaşınca kullanıcıları uyarın. Bu sınır fiziksel PostgreSQL hacmini kapsamaz. Ortak istek sınırları dakikada 20 POST ve diğer yöntemlerde 300 istektir. İlk grubu küçük tutun. Eşzamanlılık ölçümleri kapasite garantisi sağlamaz.
- [ ] Yönetici ekranında kuyruk, 5 dakikayı aşan işler, son saatteki hatalar ve maliyeti bilinmeyen çağrıları kontrol edin. Bir açıklanamayan maliyet veya çift kesintide yeni üretim ve siparişleri durdurun. GET ve PUT /api/saas/admin/operations yönetici oturumu gerektirir. PUT için CSRF ve `{"paused":true}` kullanın. Kuyruktaki işler sırayla iade edilir. Başlamış çağrılar, bildirimler ve mutabakat devam edebilir. Kesin izolasyon gerekirse çıkış ağını kapatın ve sağlayıcı anahtarını iptal edin. Çözüm doğrulanınca aynı uçta false gönderin.
- [ ] Fiyat, maliyet, KVKK, saklama süresi, silme, iade ve kullanıcı destek süreçleri onaylanmadan ticari açılış yapmayın.

## AI ve onarım

Yalnız onaydan sonra ayrı OpenAI projesi, düşük yetkili anahtar, hedef model erişimi ve sağlayıcı tarafında uygulanabilir bütçe sınırı gerekir. Anahtar yalnızca staging dışındaki gizli dosyadan configtree ile okunur. [Test katmanı](provider-tests.yaml) varsayılan olarak kapalıdır. Model düzenlemesi ayrıca `SAAS_EDITS_ALLOW_PROVIDER` gerektirir. Kodu ve sohbeti göndermeden önce kullanıcı onayı ve veri kontrolü gerekir. Kalıp taraması tüm sırları bulamaz.

En fazla 80 metin dosyası, 250.000 karakter/dosya, 1.500.000 karakter seri proje ve düzenleme için 24.000 karakter kaynak sınırı vardır. Son altı komut bağlama eklenir. Gerçek giriş sınırı token ön kontrolünde daha düşük olabilir. Eksik model yanıtını birleştirmeyin. Kısmi yanıtı tekrar tekrar ücretli çağrıya göndermeyin. Adayı ayrı inceleyin. Otomatik yerel sözdizimi önerisi tek dosyada en fazla bir eksik kapanış için yapılır. Kullanıcı onayı olmadan kaynak değişmez. Geçerli görünüp sonradan derlenemeyen adaylar ücretli sayılabilir. Ticari beta öncesi bu durumun iade politikasını kararlaştırın.

Yerel Node/SQLite başlangıç projesini `python3 scripts/local-preview.py proje.zip onizleme.png` ile test edin. Hedef yeni bir dosya olmalı. İzole Docker işlemindeki dört sabit rotanın yanıtı alınır. Sunucu kapandıktan sonra temiz Chromium oturumunda PNG üretilir. Bu araç yalnız güvenilir dört dosyalı test şablonları içindir. Genel amaçlı kod barındırma servisi olarak kullanmayın. Her proje için ayrı geçici dizin, salt okunur bağlama, kapalı dış ağ, 0,5 CPU, 192 MiB RAM, 16 MiB geçici disk, 48 işlem ve 30 saniye çalışma sınırı vardır.

## Kârlılık ve test bütçesi

Paket fiyatları değiştirilmedi. Yönetici finans raporunda test satışı, simüle edilmiş tüketim, sağlayıcı tüketimi ve faturayla doğrulanan maliyet ayrı gösterilir. USD tutarı için giriş, önbellek ve çıkış tokenlarını modelin birim fiyatlarıyla çarpıp toplayın. Faturayı aynı işe bağlayın ve önceki tahminin üzerine eklemeyin. Kur, komisyon ve sunucu giderlerini belgeyle güncelleyin. Varsayılan kur canlı kur değildir.

Net katkı = iade ve ters ibraz sonrası gelir − tahsilat komisyonu − doğrulanmış model gideri ve kur farkı − aynı döneme ait altyapı gideri. Vergi ve diğer işletme giderlerini ayrıca değerlendirin. Canlı tahsilat bulunmadığından ölçülmüş ticari marj yoktur.

| Model | Maksimum giriş / çıkış | Tam kullanım için tahmini USD | 10 deneme |
|---|---|---:|---:|
| Ekonomik | 3072 / 2048 | 0,011520 | 0,11520 |
| Gelişmiş | 4096 / 2400 | 0,046240 | 0,46240 |

Depodaki tarife ile üst tahmin 0,57760 USD. Güncel fiyat, token sayma bedeli, vergi, model erişimi ve minimum bakiye ayrıca doğrulanmalı. Başarısız çağrılar ve onarımlar da 20 deneme içinde sayılır. İlk iki denemeden sonra mutabakat yapın. Tahmin belirsizse durun. Uygulama içi toplam 4 USD koruması dış faturayı sınırlamaz. Otomatik yükleme kapalı ve tüm masraflarla 5 USD üst sınırı garanti edilmedikçe gerçek testi başlatmayın.

## Diğer sağlayıcılar

**GitHub App.** Test hesabında yalnız seçilen özel repo ve Contents write izni, HTTPS /api/saas/github/callback adresi ve ayrı App kimliği gerekir. App istemci sırrı ve özel anahtarı yalnız sunucu tarafında saklanmalı. State, PKCE ve tek kullanımlı yetkilendirme test adaptörü hazır. Canlı callback, kod değişimi, kurulum ve kullanıcı sahipliği doğrulaması, kısa ömürlü token ve gerçek aktarım kapalı kalır. Workflow veya organizasyon yönetim izni istemeyin.

**SMTP.** Doğrulanmış alan adı, SPF/DKIM/DMARC, sınırlı gönderici ve test alıcısı kullanın. Onaydan sonra compose.yaml ile smtp.yaml katmanını birleştirin. SMTP_HOST, SMTP_FROM ve repo dışındaki STAGE_SECRETS içinde smtp-user ve smtp-password gerekir. 587 portu, zorunlu STARTTLS ve sunucu adı kontrolü kullanılır. TLS hatasında düz metne dönmeyin. Davet, şifre sıfırlama, 15 dakika geçerlilik ve yeniden kullanım reddini kontrol edin. Teslimat maliyeti hesap planına bağlıdır.

**iyzico sandbox.** Ayrı sandbox satıcı hesabı, test anahtarları, test kartları, HTTPS callback ve imzalı webhook kaydı gerekir. Canlı kart veya canlı API kullanmayın.

1. Katalogdan fiyatı ve krediyi okuyun. Yanlış fiyat, farklı kullanıcı ve doğrulanmamış e-posta ile siparişin reddini kontrol edin.
2. Aynı istek kimliğiyle iki kez başlatın. Tek sipariş, tek ödeme oturumu ve doğrulama öncesi sıfır kredi bekleyin.
3. Test kartında başarılı, reddedilen, terk edilen ve geciken ödeme deneyin. Tutar, para birimi, sağlayıcı kimliği ve sipariş eşleşmesini sunucudan doğrulayın.
4. Hatalı imza, eksik alan, tekrar ve sıra dışı webhook deneyin. İmza ve sağlayıcı teyidi olmadan bakiye değişmemeli. Callback ve webhook yarışında tek yükleme bekleyin.
5. Tam iade, tekrarlı iade, harcanmış kredi, ters ibraz ve zaman aşımı deneyin. Belirsiz iadeyi tekrar göndermeden sağlayıcı kaydıyla uzlaştırın. Borç ve defter toplamlarını karşılaştırın.
6. Yalnızca maskelenmiş olay kimliklerini saklayın. Test sonunda ödeme modunu kapatın, tüneli kaldırın ve test sırlarını döndürün.
