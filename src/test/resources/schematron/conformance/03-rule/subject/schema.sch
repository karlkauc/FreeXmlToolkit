<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order" subject="@total">
      <!-- the finding is about the rule's subject -->
      <assert test="number(@total) ge 0">Negative total</assert>
      <!-- the check's own subject wins -->
      <assert test="@id" subject="item[1]">Missing id</assert>
      <report test="count(item) gt 1" subject="item[last()]">Many items</report>
    </rule>
  </pattern>
</schema>
