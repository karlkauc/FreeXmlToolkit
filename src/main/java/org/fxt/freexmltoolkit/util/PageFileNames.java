package org.fxt.freexmltoolkit.util;

/**
 * File names made from names in a schema. Nothing checks that such a name is an NCName, so
 * {@code name="../../index"} must not become a path.
 */
public final class PageFileNames {

    private PageFileNames() {
    }

    /**
     * @return {@code name} when it is a plain file name, else the name with every other character replaced and a hash of
     *         the original appended (two names never share a file)
     */
    public static String of(String name) {
        if (name.matches("[\\p{L}\\p{N}_][\\p{L}\\p{M}\\p{N}._-]*")) {
            return name;
        }
        return "_" + name.replaceAll("[^\\p{L}\\p{N}_-]", "_") + "_"
                + org.apache.commons.codec.digest.DigestUtils.md5Hex(name).substring(0, 8);
    }
}
