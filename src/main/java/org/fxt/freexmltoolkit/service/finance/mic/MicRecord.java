package org.fxt.freexmltoolkit.service.finance.mic;

/**
 * One entry of the ISO 10383 list of Market Identifier Codes (a row of {@code ISO10383_MIC.csv}).
 *
 * @param mic          the code
 * @param operatingMic the market's operating MIC (the code itself for an operating MIC)
 * @param segment      whether it is a market segment ({@code SGMT}) rather than an operating MIC ({@code OPRT})
 * @param name         the market name / institution description
 * @param legalEntity  the operator's legal name (may be empty)
 * @param lei          the operator's LEI (may be empty)
 * @param category     the market category code ({@code RMKT}, {@code MLTF}, …)
 * @param country      the ISO 3166 country code
 * @param city         the city
 * @param website      the website (without scheme, as the list has it)
 * @param status       {@code ACTIVE}, {@code EXPIRED} or {@code UPDATED}
 * @param expiry       the expiry date ({@code YYYYMMDD}) of an expired code, else empty
 */
public record MicRecord(String mic, String operatingMic, boolean segment, String name, String legalEntity, String lei,
                        String category, String country, String city, String website, String status, String expiry) {

    /** The page of the ISO 10383 list (it has no page per code). */
    public static final String LIST_URL = "https://www.iso20022.org/market-identifier-codes";

    /** Codes for "no market": {@code XXXX} (not listed) and {@code XOFF} (off exchange). Never a finding. */
    public static boolean isNoMarket(String mic) {
        return "XXXX".equals(mic) || "XOFF".equals(mic);
    }

    /** Severity of a {@link Problem}. */
    public enum Severity { ERROR, WARNING }

    /** What is wrong with a MIC. */
    public record Problem(Severity severity, String message) {
    }

    /** @return whether the code is expired */
    public boolean expired() {
        return "EXPIRED".equalsIgnoreCase(status);
    }

    /** @return the problem of a code found in the list, or {@code null} */
    public Problem problem() {
        if (expired()) {
            return new Problem(Severity.WARNING, "MIC " + mic + " (" + name + ") is expired"
                    + (expiry == null || expiry.isBlank() ? "." : " since " + date(expiry) + "."));
        }
        return null;
    }

    /** @return the problem of a code that is not in the list */
    public static Problem unknown(String mic) {
        return new Problem(Severity.ERROR, "MIC " + mic + " is not in the ISO 10383 list of market identifier codes.");
    }

    /** @return the page where the code can be looked up */
    public String searchUrl() {
        return LIST_URL;
    }

    /** @return one line for lists */
    public String summary() {
        return mic + ": " + name + (country == null || country.isBlank() ? "" : ", " + country)
                + (segment ? " - segment of " + operatingMic : "") + (expired() ? " - expired" : "");
    }

    /** {@code 20210927} → {@code 2021-09-27}; anything else unchanged. */
    static String date(String yyyymmdd) {
        return yyyymmdd != null && yyyymmdd.matches("\\d{8}")
                ? yyyymmdd.substring(0, 4) + "-" + yyyymmdd.substring(4, 6) + "-" + yyyymmdd.substring(6)
                : yyyymmdd;
    }

    /** @return the expiry date as {@code YYYY-MM-DD}, or empty */
    public String expiryDate() {
        return expiry == null || expiry.isBlank() ? "" : date(expiry);
    }
}
