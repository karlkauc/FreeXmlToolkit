<?xml version="1.0" encoding="UTF-8"?>
<pattern xmlns="http://purl.oclc.org/dsdl/schematron" id="sign">
  <rule context="order"><assert test="number(@total) ge 0">Negative total</assert></rule>
</pattern>
