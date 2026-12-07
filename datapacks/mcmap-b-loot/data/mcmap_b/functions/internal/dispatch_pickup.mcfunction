execute on target if entity @s[distance=..5,gamemode=!spectator] run function mcmap_b:internal/pickup
execute if entity @e[type=minecraft:interaction,tag=mcb_pickup,distance=..0.02,sort=nearest,limit=1] run data remove entity @s interaction
