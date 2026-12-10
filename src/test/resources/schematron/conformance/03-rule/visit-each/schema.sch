<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order" visit-each="item">
      <assert test="number(@qty) gt 0">Item <value-of select="count(preceding-sibling::item) + 1"/> of order <value-of select="../@id"/> has no quantity</assert>
      <report test="number(@price) lt 0">Negative price <value-of select="@price"/></report>
    </rule>
  </pattern>
</schema>
