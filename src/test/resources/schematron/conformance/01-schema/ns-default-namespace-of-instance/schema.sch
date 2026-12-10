<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <!-- an unprefixed name means "no namespace": it does not match elements in a default namespace -->
    <rule context="item">
      <report test="true()">Item</report>
    </rule>
  </pattern>
</schema>
