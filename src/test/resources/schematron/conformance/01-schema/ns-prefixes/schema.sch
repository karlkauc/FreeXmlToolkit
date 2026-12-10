<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <ns prefix="a" uri="urn:a"/>
  <ns prefix="bb" uri="urn:b"/>
  <pattern>
    <rule context="a:root/bb:item">
      <assert test="@code">Coded item needs a code</assert>
    </rule>
    <rule context="item">
      <report test="true()">Item without namespace</report>
    </rule>
  </pattern>
</schema>
