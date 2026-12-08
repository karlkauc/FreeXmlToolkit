<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <pattern>
    <!-- the rule fires on each order, its checks run once for each of its items -->
    <rule context="order" visit-each="item">
      <assert test="number(@qty) gt 0">Item of order <value-of select="../@id"/> has no quantity</assert>
    </rule>
  </pattern>
</schema>
