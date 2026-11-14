package com.shop.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

// Writes and sends the email "your order is paid". MailSender is Spring Boot's JavaMailSender, made from spring.mail.*
// (the server's address in config-repo/notification-service-dev.properties: Mailpit). It speaks SMTP to the server and
// throws a MailException when that does not work: MailSendException when the server cannot be reached or refuses
@Component
class OrderConfirmations {

    private final MailSender mailSender;
    private final String from;

    OrderConfirmations(MailSender mailSender, @Value("${notification.mail.from}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    void send(OrderPaid order) {
        SimpleMailMessage mail = new SimpleMailMessage(); // plain text: no HTML, no attachments
        mail.setFrom(from);
        mail.setTo(order.customerEmail());
        mail.setSubject("Your order " + order.orderId() + " is paid");
        mail.setText(text(order));
        mailSender.send(mail);
    }

    private static String text(OrderPaid order) {
        String lines = order.items().stream()
                .map(item -> "  %d x %s, %s each".formatted(item.quantity(), item.productName(), item.unitPrice()))
                .collect(Collectors.joining("\n"));
        return """
                Hello,

                thank you for your order %d. We have received your payment.

                %s

                Total: %s

                Your Shop
                """.formatted(order.orderId(), lines, order.total());
    }
}
