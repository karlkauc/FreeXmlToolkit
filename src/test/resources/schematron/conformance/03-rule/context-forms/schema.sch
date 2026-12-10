<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="/"><report test="orders">Root node</report></rule>
  </pattern>
  <pattern>
    <rule context="@total"><assert test=". castable as xs:decimal and number(.) ge 0">Total <value-of select="."/> invalid</assert></rule>
  </pattern>
  <pattern>
    <rule context="note/text()"><report test="contains(., 'TODO')">Open note</report></rule>
  </pattern>
  <pattern>
    <rule context="order[item[number(@price) lt 0]]"><report test="true()">Order with a negative price</report></rule>
  </pattern>
  <pattern>
    <rule context="item[@qty = '0'] | note"><report test="true()">Union: <name/></report></rule>
  </pattern>
  <pattern>
    <rule context="orders/order[last()]"><report test="true()">Last order</report></rule>
  </pattern>
</schema>
