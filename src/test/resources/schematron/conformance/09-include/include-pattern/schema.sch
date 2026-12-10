<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <include href="inc/sign.sch"/>
  <pattern>
    <rule context="order"><assert test="@id">Missing id</assert></rule>
  </pattern>
</schema>
