<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <extends href="lib/order-rules.sch"/>
  <pattern>
    <rule context="order"><extends rule="has-id"/></rule>
    <rule context="item"><extends rule="has-quantity"/></rule>
  </pattern>
</schema>
