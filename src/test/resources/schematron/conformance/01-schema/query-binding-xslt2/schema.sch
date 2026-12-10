<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
  <ns prefix="xs" uri="http://www.w3.org/2001/XMLSchema"/>
  <pattern>
    <rule context="order">
      <assert test="every $i in item satisfies xs:integer($i/@qty) gt 0">Every item needs a quantity</assert>
    </rule>
  </pattern>
</schema>
