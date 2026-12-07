summon minecraft:interaction ~ ~ ~ {width:0.95f,height:0.55f,response:1b,Tags:["mcb_pickup"]}
execute if entity @e[type=minecraft:interaction,tag=mcb_pickup,distance=..0.02,sort=nearest,limit=1] run scoreboard players add $spawned mcb_test 1
