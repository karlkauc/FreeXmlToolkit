<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order[1]">
      <assert test="false()">An <emph>important</emph> <dir value="ltr">left to right</dir> <span class="x">span</span> text</assert>
    </rule>
  </pattern>
</schema>
