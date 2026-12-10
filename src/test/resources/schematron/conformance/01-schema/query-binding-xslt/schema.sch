<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt">
  <pattern>
    <rule context="order">
      <assert test="count(item) &gt; 0 and string-length(@id) &gt; 0">Order needs an id and items</assert>
    </rule>
  </pattern>
</schema>
