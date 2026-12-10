<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" id="s1" schemaVersion="1.2.3" schematronEdition="2025" fpi="-//X//S" see="https://example.org/s" icon="s.png" xml:lang="en">
  <title>Order rules</title>
  <p>Rules for orders.</p>
  <pattern id="p" see="https://example.org/p" icon="i.png" fpi="-//X//P">
    <title>Totals</title>
    <p>Totals must not be negative.</p>
    <rule context="order" fpi="-//X//R" see="https://example.org/r" icon="r.png">
      <p>Each order.</p>
      <assert test="number(@total) ge 0" fpi="-//X//A" see="https://example.org/a" icon="a.png">Negative total</assert>
    </rule>
  </pattern>
</schema>
