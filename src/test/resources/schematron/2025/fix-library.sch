<?xml version="1.0" encoding="UTF-8"?>
<library xmlns="http://purl.oclc.org/dsdl/schematron"
         xmlns:sqf="http://www.schematron-quickfix.com/validator/process">
  <rules>
    <rule abstract="true" id="needs-id">
      <assert test="@id" id="order-id" sqf:fix="add-id">An order needs an id</assert>
      <sqf:fix id="add-id">
        <sqf:description><sqf:title>Add an id</sqf:title></sqf:description>
        <sqf:add node-type="attribute" target="id" select="generate-id()"/>
      </sqf:fix>
    </rule>
  </rules>
</library>
