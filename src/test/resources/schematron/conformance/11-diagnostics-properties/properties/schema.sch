<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <pattern>
    <rule context="order">
      <assert test="@id" properties="code owner">Missing id</assert>
      <report test="number(@total) lt 0" properties="code">Negative</report>
    </rule>
  </pattern>
  <properties>
    <property id="code" role="error-code" scheme="urn:codes">ORD-<value-of select="count(preceding-sibling::order) + 1"/></property>
    <property id="owner">sales</property>
  </properties>
</schema>
