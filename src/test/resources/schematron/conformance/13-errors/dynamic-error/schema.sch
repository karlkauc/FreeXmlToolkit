<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern><rule context="order"><assert test="xs:integer(@total) div 0 gt 0">Never shown</assert></rule></pattern>
</schema>
