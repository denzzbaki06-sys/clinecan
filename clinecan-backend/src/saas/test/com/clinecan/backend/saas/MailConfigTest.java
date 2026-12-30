package com.clinecan.backend.saas;

import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import static org.junit.jupiter.api.Assertions.*;

class MailConfigTest {
    @Test void externalRelayRequiresExplicitOptInAuthenticationAndVerifiedTls(){
        var sender=new JavaMailSenderImpl();
        sender.setHost("relay.example.org");
        sender.setPort(587);
        sender.setUsername("fixture");
        sender.setPassword("fixture");
        var properties=sender.getJavaMailProperties();
        for(String name:new String[]{"auth","starttls.enable","starttls.required","ssl.checkserveridentity"})
            properties.setProperty("mail.smtp."+name,"true");
        assertThrows(IllegalStateException.class,()->new AccountMail(null,sender,null,null,"test@example.org",false));
        assertDoesNotThrow(()->new AccountMail(null,sender,null,null,"test@example.org",true));
        properties.setProperty("mail.smtp.starttls.required","false");
        assertThrows(IllegalStateException.class,()->new AccountMail(null,sender,null,null,"test@example.org",true));
    }
}
