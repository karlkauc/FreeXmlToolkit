<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order">
      <assert id="A1" test="@id" flag="incomplete">Missing id</assert>
      <report id="R1" test="number(@total) lt 0" flag="negative" role="info">Negative total</report>
    </rule>
  </pattern>
</schema>
