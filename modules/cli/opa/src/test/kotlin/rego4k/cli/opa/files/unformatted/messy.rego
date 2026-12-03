package   messy
import rego.v1
allow   if {
  input.x==1
    input.y == 2 }

deny contains "no"   if   not allow
