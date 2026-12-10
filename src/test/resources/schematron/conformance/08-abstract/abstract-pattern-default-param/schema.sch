<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <pattern abstract="true" id="required">
    <param name="element"/>
    <param name="attribute" value="@id"/>
    <rule context="$element">
      <assert test="$attribute">Missing <value-of select="'$attribute'"/></assert>
    </rule>
  </pattern>
  <pattern is-a="required">
    <param name="element" value="order"/>
  </pattern>
</schema>
