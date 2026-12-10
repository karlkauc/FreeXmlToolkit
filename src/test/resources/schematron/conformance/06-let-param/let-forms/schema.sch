<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <let name="limit" value="10" as="xs:integer"/>
  <!-- element content (no @value): the elements themselves, here in no namespace -->
  <let name="codes">
    <code xmlns="">A</code>
    <code xmlns="">B</code>
  </let>
  <pattern>
    <rule context="order">
      <let name="count" value="count(item)" as="xs:integer"/>
      <let name="first" value="item[1]"/>
      <assert test="$count lt $limit">Too many items</assert>
      <report test="$first/@qty = '0'">First item <value-of select="$first/@price"/> has no quantity</report>
      <report test="@id = 'o1' and count($codes[self::code]) = 2">Codes <value-of select="$codes[self::code]"/></report>
    </rule>
  </pattern>
</schema>
