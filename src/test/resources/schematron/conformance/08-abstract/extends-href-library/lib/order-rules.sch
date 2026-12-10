<?xml version="1.0" encoding="UTF-8"?>
<library xmlns="http://purl.oclc.org/dsdl/schematron">
  <rules>
    <rule abstract="true" id="has-id"><assert test="@id">Needs an id</assert></rule>
    <rule abstract="true" id="has-quantity"><assert test="number(@qty) gt 0">Needs a quantity</assert></rule>
  </rules>
</library>
