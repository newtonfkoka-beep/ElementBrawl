# ElementBrawl (Paper 26.3)

## Build and install
1. Install JDK 25 and Maven (or use the included GitHub workflow).
2. In this folder run: mvn package
3. Copy target/ElementBrawl.jar into your server's plugins folder and restart.

## Commands
/brawl select  open the element menu
/brawl info    show your element's passives and powers
/brawl reset   remove your element
/power 1|2|3   use an active (3 is the ultimate)
Shortcuts: sneak+F = power 1, sneak+Q = power 2

## Notes
- Teammates = same vanilla scoreboard team (/team add, /team join).
- Weakness: you take 10% more ability damage from the element you are weak to.
- Balance numbers are in Element.java (cooldowns) and Powers.java (damage).
