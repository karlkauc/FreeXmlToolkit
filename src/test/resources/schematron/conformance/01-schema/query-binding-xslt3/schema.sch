<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order">
      <let name="totals" value="map { 'sum': sum(item/(@qty * @price)) }"/>
      <assert test="item => count() gt 0 and $totals?sum ge 0">Order value <value-of select="$totals?sum"/> is negative</assert>
    </rule>
  </pattern>
</schema>
