<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern abstract="true" id="required">
    <param name="element"/>
    <rule context="$element"><assert test="@id">Missing id</assert></rule>
  </pattern>
  <pattern is-a="required"/>
</schema>
