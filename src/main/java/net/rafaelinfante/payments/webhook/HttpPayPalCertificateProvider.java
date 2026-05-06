package net.rafaelinfante.payments.webhook;

import java.io.InputStream;
import java.net.URI;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Fetches and caches PayPal webhook certificates. The cert URL is attacker-influenced (it
 * arrives in a header), so the host is checked against PayPal's domains before any fetch to
 * avoid being turned into an SSRF primitive.
 */
@Component
class HttpPayPalCertificateProvider implements PayPalCertificateProvider {

    private final Map<String, PublicKey> cache = new ConcurrentHashMap<>();

    @Override
    public PublicKey resolve(String certUrl) {
        return cache.computeIfAbsent(certUrl, HttpPayPalCertificateProvider::fetch);
    }

    private static PublicKey fetch(String certUrl) {
        URI uri = URI.create(certUrl);
        String host = uri.getHost();
        if (host == null || !(host.equals("paypal.com")
                || host.endsWith(".paypal.com") || host.endsWith(".paypalobjects.com"))) {
            throw new WebhookVerificationException("untrusted PayPal certificate host: " + host);
        }
        try (InputStream in = uri.toURL().openStream()) {
            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(in);
            return certificate.getPublicKey();
        } catch (Exception e) {
            throw new WebhookVerificationException("could not load PayPal certificate: " + e.getMessage());
        }
    }
}
