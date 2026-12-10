<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <phase id="p"><active pattern="missing"/></phase>
  <pattern id="a"><rule context="order"><assert test="@id">Missing id</assert></rule></pattern>
</schema>
