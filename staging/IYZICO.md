# Phase 6.1 • iyzico sandbox

## Anahtarsız doğrulama

- `bash staging/iyzico-check.sh` yalnız Compose yapılandırmasını okur. Normal staging ödemeleri kapalı tutar.
- Java 21 ve boş yerel PostgreSQL test veritabanı ile CI'daki saas ortamını kullanın. Backend dizininde `./mvnw -Psaas -Dtest=IyzicoSandboxTest,PaymentsTest test` çalıştırın. SDK ve sağlayıcı çağrıları taklittir.
- CI private-stage yerel TLS üzerinden GET ve yetkisiz POST isteklerinin reddini, bakiyenin değişmediğini sınar.

## Anahtarlar ve açık onay sonrasında

1. Ayrı bir deneme veritabanı ve erişim kontrollü staging kullanın. STAGE_SECRETS için depo dışında yeni bir mutlak dizin seçin ve `staging/ops.sh init` çalıştırın. Dizini 0700 tutun. Yalnız iyzico sandbox anahtarlarını sır yöneticisinden sandbox-key ve sandbox-secret dosyalarına aktarın. Dosyalar konteynerde UID 10001 tarafından okunabilmeli. Anahtarları komut satırına, loglara, Git'e veya Vercel'e koymayın.
2. IYZICO_STAGE_HOST değerini denetiminizdeki staging alan adıyla ayarlayın. Şema, port ve yol eklemeyin. certificate.pem ve tls.key dosyalarını bu alan adına ait güvenilir sertifika zinciri ve anahtarla değiştirin. HTTPS 443 girişini aynı makinedeki 127.0.0.1:8443 hedefine TLS geçişiyle yönlendirin. API ve PostgreSQL portlarını açmayın.
3. Yalnız şu iki dosyayı kullanın. `docker compose -f staging/compose.yaml -f staging/iyzico-sandbox.yaml config -q` kontrolünden sonra onayla aynı komutta `config -q` yerine `up -d --build` kullanın. OpenAI anahtarı gerekmez. API dış erişimini güvenlik duvarında sandbox-api.iyzipay.com:443 ile sınırlayın.
4. Callback otomatik olarak `https://<host>/api/saas/payments/callback` olur. Sandbox panelinde HPP webhook için `https://<host>/api/saas/payments/webhook` ve X-IYZ-SIGNATURE-V3 etkinleştirin. Yalnız bu iki POST yolu Basic Auth dışında kalır. Gerçek kart kullanmayın.
5. Davetli ve doğrulanmış test hesabıyla katalogda IYZICO_SANDBOX ve AI için SIMULATION doğrulayın. Başlangıç bakiyesini B ve paket kredisini K olarak kaydedin.

| Deneme | Beklenen sonuç |
|---|---|
| Sandbox başarılı kart | Sunucu imza, sipariş, tutar, TRY ve fraud sonucunu doğrulayınca PAID ve B+K |
| Reddedilen test kartı | İmzalı FAILURE ile FAILED, bakiye B. Bildirim yoksa PENDING kalabilir, manuel kredi eklemeyin |
| Tarayıcı dönüşü olmadan başarı | Webhook veya mutabakat ile tek PURCHASE |
| Aynı bildirimi tekrar gönderme ve callback | Tek PURCHASE, bakiye B+K |
| İmzasız webhook | 403 ve değişmeyen bakiye |
| Harcama öncesi yönetici tam iadesi ve tekrar | Tek REFUND, REFUNDED ve B. Eski başarı bildirimi etkisiz |
| Belirsiz iade | REFUND_PENDING. Sağlayıcı kaydıyla mutabakat öncesi tekrar iade göndermeyin |

Her denemede yeni sipariş kullanın. Sandbox paneli ile payment_order, payment_event ve credit_transaction kayıtlarını karşılaştırın. Yalnız sipariş kimliği, durum, kredi farkı ve zamanı raporlayın. Uyuşmazlıkta yeni siparişleri durdurun. Sonunda dış girişi kapatın, sandbox sırlarını kaldırın ve temel compose.yaml ile API'yi yeniden oluşturup DISABLED kontrol edin.
