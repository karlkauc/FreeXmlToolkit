<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern><rule context="order"><assert test="@id" diagnostics="nowhere">Missing id</assert></rule></pattern>
</schema>
