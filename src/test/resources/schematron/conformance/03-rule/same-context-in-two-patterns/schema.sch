<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order"><report test="true()">First pattern</report></rule>
  </pattern>
  <pattern>
    <rule context="order"><report test="true()">Second pattern</report></rule>
  </pattern>
</schema>
