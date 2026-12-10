<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" >
  <pattern>
    <rule context="order">
      <assert test="(item ! number(@qty)) => sum() gt 1">Order <value-of select="@id"/> has too few pieces</assert>
    </rule>
  </pattern>
</schema>
