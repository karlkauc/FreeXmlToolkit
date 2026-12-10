<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <!-- a node is handled by the first rule of the pattern whose context matches it -->
    <rule context="order[@id]">
      <report test="true()">Order with id</report>
    </rule>
    <rule context="order">
      <report test="true()">Any order</report>
    </rule>
  </pattern>
</schema>
