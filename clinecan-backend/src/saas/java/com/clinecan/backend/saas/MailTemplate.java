package com.clinecan.backend.saas;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.util.Properties;
import org.springframework.web.util.HtmlUtils;

record MailTemplate(String title,String text) {
    static MailTemplate render(String kind,boolean en,int credits) {
        return switch(kind){
            case "VERIFY" -> en ? new MailTemplate("Verify your email","Enter this code in ClineCan within 15 minutes. Never share it.")
                : new MailTemplate("E-postanı doğrula","Bu kodu 15 dakika içinde ClineCan’e gir. Kimseyle paylaşma.");
            case "RESET" -> en ? new MailTemplate("Reset your password","Enter this code within 15 minutes. Never share it. Ignore this message if you did not request it.")
                : new MailTemplate("Şifreni sıfırla","Bu kodu 15 dakika içinde kullan. Kimseyle paylaşma. İsteği sen yapmadıysan bu e-postayı yok say.");
            case "WELCOME" -> en ? new MailTemplate("Welcome to ClineCan","Your email is verified. You can now start your first project.")
                : new MailTemplate("ClineCan’e hoş geldin","E-postan doğrulandı. İlk projeni oluşturmaya başlayabilirsin.");
            case "SECURITY" -> en ? new MailTemplate("Password changed","Your previous sessions have been invalidated. If this was not you, reset your password immediately and secure your email account.")
                : new MailTemplate("Şifren değiştirildi","Önceki oturumların kapatıldı. Bu işlemi sen yapmadıysan hemen şifreni sıfırla ve e-posta hesabını güvene al.");
            case "PAID" -> en ? new MailTemplate("Test purchase confirmed",credits+" credits added. No real charge was made.")
                : new MailTemplate("Test satın alımı onaylandı",credits+" kredi yüklendi. Gerçek tahsilat yapılmadı.");
            case "REFUNDED","CHARGEBACK" -> en ? new MailTemplate("Test payment reversed",credits+" credits reversed. Check your wallet history for details.")
                : new MailTemplate("Test ödemesi iade edildi",credits+" kredi geri alındı. Ayrıntıları cüzdan geçmişinde görebilirsin.");
            default -> throw new IllegalArgumentException();
        };
    }

    MimeMessage message(String from,String email,String code,boolean en) throws MessagingException {
        var message=new MimeMessage(Session.getInstance(new Properties()));
        message.setFrom(new InternetAddress(from,true));
        message.setRecipient(Message.RecipientType.TO,new InternetAddress(email,true));
        message.setSubject("ClineCan · "+title,"UTF-8");
        var parts=new MimeMultipart("alternative");
        var plain=new MimeBodyPart();
        plain.setText("ClineCan · "+title+"\n\n"+text+(code==null?"":"\n"+code),"UTF-8");
        parts.addBodyPart(plain);
        var html=new MimeBodyPart();
        html.setText("""
            <!doctype html><html lang="%s"><body style="margin:0;background:#0e0b09;padding:24px">
            <div style="max-width:540px;margin:auto;background:#1b110b;border:1px solid #603b25;border-radius:16px;padding:24px;color:#fff0dc;font:16px/1.6 Arial,sans-serif">
            <strong>Cline<span style="color:#e89b5b">Can</span></strong>
            <h1 style="font-size:22px">%s</h1><p style="color:#eed0a8">%s</p>%s</div></body></html>
            """.formatted(en?"en":"tr",HtmlUtils.htmlEscape(title),HtmlUtils.htmlEscape(text),
                code==null?"":"<p style=\"word-break:break-all;color:#e89b5b\">"+HtmlUtils.htmlEscape(code)+"</p>"),
                "UTF-8","html");
        parts.addBodyPart(html);
        message.setContent(parts);
        return message;
    }
}
