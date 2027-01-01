package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The picture of {@code format-number()} as a person chooses it.
 *
 * @param characters the decimal format it is written for
 * @param decimals   places behind the decimal separator, always shown
 * @param thousands  whether thousands are separated
 */
public record NumberPicture(DecimalFormats.Format characters, int decimals, boolean thousands) {

    /** More places make no sense for a number with about 15 digits. */
    public static final int MAX_DECIMALS = 10;

    /** @return the picture, such as {@code #.##0,00} */
    public String text() {
        return (thousands ? "#" + characters.grouping() + "##0" : "0")
                + (decimals == 0 ? "" : characters.decimal() + "0".repeat(decimals));
    }

    /** @return empty for a picture that says more, such as one with a percent sign or with places that may be missing */
    public static Optional<NumberPicture> read(String picture, DecimalFormats.Format characters) {
        Matcher matcher = Pattern.compile("(#*0|#+" + Pattern.quote(String.valueOf(characters.grouping())) + "##0)(?:"
                + Pattern.quote(String.valueOf(characters.decimal())) + "(0{1," + MAX_DECIMALS + "}))?").matcher(picture);
        return !matcher.matches() ? Optional.empty() : Optional.of(new NumberPicture(characters,
                matcher.group(2) == null ? 0 : matcher.group(2).length(),
                matcher.group(1).indexOf(characters.grouping()) >= 0));
    }
}
