<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order[1]">
      <assert test="false()">
         Spread over
         several    lines
      </assert>
      <assert test="false()"/>
    </rule>
  </pattern>
</schema>
