<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern id="sign">
    <rule context="order">
      <assert test="number(@total) ge 0">Negative total</assert>
    </rule>
  </pattern>
  <pattern id="ids">
    <rule context="order">
      <assert test="@id">Missing id</assert>
    </rule>
  </pattern>
</schema>
