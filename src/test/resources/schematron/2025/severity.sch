<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <let name="level" value="'warning'"/>
  <pattern id="items">
    <rule context="item">
      <assert test="number(@qty) gt 0" severity="fatal">Quantity must be positive</assert>
      <assert test="number(@price) ge 0" severity="error">Price must not be negative</assert>
      <report test="number(@qty) = 1" severity="info">Single item</report>
      <report test="number(@price) gt 15" severity="$level">Expensive item</report>
    </rule>
  </pattern>
</schema>
