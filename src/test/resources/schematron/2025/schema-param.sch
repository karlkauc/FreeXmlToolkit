<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <param name="max-total" value="10"/>
  <pattern>
    <rule context="order">
      <let name="total" value="number(@total)" as="xs:double"/>
      <assert test="$total le $max-total">Total <value-of select="$total"/> is above <value-of select="$max-total"/></assert>
    </rule>
  </pattern>
</schema>
