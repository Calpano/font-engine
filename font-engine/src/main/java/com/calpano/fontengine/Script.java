package com.calpano.fontengine;

/** The scripts whose rules of a font are applied. All are written from left to right. */
public enum Script {
    LATIN("latn"),
    GREEK("grek"),
    CYRILLIC("cyrl");

    private final String tag;

    Script(String tag) {
        this.tag = tag;
    }

    /** As OpenType calls it. */
    public String tag() {
        return tag;
    }
}
