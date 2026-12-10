<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025" defaultPhase="second">
  <phase id="second" from="/orders/order[2]">
    <active pattern="a"/>
  </phase>
  <pattern id="a">
    <rule context="order"><report test="true()">Order <value-of select="count(preceding-sibling::order) + 1"/></report></rule>
  </pattern>
</schema>
