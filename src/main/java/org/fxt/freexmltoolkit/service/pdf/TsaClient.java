package org.fxt.freexmltoolkit.service.pdf;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;

import org.bouncycastle.asn1.nist.NISTObjectIdentifiers;
import org.bouncycastle.tsp.TSPException;
import org.bouncycastle.tsp.TimeStampRequest;
import org.bouncycastle.tsp.TimeStampRequestGenerator;
import org.bouncycastle.tsp.TimeStampResponse;
import org.bouncycastle.tsp.TimeStampToken;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ConnectionService;
import org.fxt.freexmltoolkit.util.Sha256;

/**
 * An RFC 3161 time-stamp client: asks a time-stamp authority (TSA) to sign the SHA-256 of some data with its time.
 * Requests go through {@link ConnectionService} (proxy, proxy authentication, certificate settings).
 */
public final class TsaClient {

    /** A time-stamp that could not be obtained or was not valid; says why. */
    public static final class TsaException extends IOException {
        private static final long serialVersionUID = 1L;

        public TsaException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final URI url;
    private final ConnectionService connections;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param url         the TSA's HTTP(S) address, e.g. {@code http://timestamp.digicert.com}
     * @param connections the application's connection service
     */
    public TsaClient(URI url, ConnectionService connections) {
        this.url = url;
        this.connections = connections;
    }

    public URI url() {
        return url;
    }

    /**
     * @param data the data to time-stamp (its SHA-256 is sent, never the data)
     * @return the TSA's token, checked against the request (imprint, nonce, status)
     * @throws TsaException when the TSA cannot be reached or refuses, or its answer does not match
     */
    public TimeStampToken stamp(byte[] data) throws TsaException {
        TimeStampRequestGenerator generator = new TimeStampRequestGenerator();
        generator.setCertReq(true);
        BigInteger nonce = new BigInteger(64, random);
        TimeStampRequest request = generator.generate(NISTObjectIdentifiers.id_sha256, Sha256.digest(data), nonce);
        ConnectionService.BinaryResponse answer;
        try {
            answer = connections.postBinary(url, "application/timestamp-query", "application/timestamp-reply",
                    request.getEncoded(), TIMEOUT);
        } catch (IOException e) {
            throw new TsaException(I18n.t("TsaClient.unreachable", url.getHost(), String.valueOf(e.getMessage())), e);
        }
        if (answer.status() != 200) {
            throw new TsaException(I18n.t("TsaClient.http-status", url.getHost(), String.valueOf(answer.status())), null);
        }
        try {
            TimeStampResponse response = new TimeStampResponse(answer.body());
            response.validate(request);
            TimeStampToken token = response.getTimeStampToken();
            if (token == null) {
                throw new TsaException(I18n.t("TsaClient.refused", url.getHost(),
                        String.valueOf(response.getStatusString())), null);
            }
            return token;
        } catch (TsaException e) {
            throw e;
        } catch (TSPException | IOException | RuntimeException e) {
            throw new TsaException(I18n.t("TsaClient.invalid", url.getHost(), String.valueOf(e.getMessage())), e);
        }
    }
}
