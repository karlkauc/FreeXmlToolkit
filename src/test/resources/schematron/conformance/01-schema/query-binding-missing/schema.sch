<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" >
  <pattern>
    <rule context="order">
      <assert test="if (@id) then true() else false()">Order needs an id</assert>
    </rule>
  </pattern>
</schema>
