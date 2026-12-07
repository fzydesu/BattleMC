scoreboard objectives add mcb_lobby dummy
mcmap messages sync
execute unless score #selected mcb_lobby matches 1..6 run scoreboard players set #selected mcb_lobby 2
team add mcb_red
team modify mcb_red color red
team modify mcb_red friendlyFire true
team add mcb_yellow
team modify mcb_yellow color yellow
team modify mcb_yellow friendlyFire true
team add mcb_blue
team modify mcb_blue color blue
team modify mcb_blue friendlyFire true
team add mcb_green
team modify mcb_green color green
team modify mcb_green friendlyFire true
execute if score #loading mcb_lobby matches 1 run schedule function mcmap_lobby:map/poll 5t replace
execute if score #loading mcb_lobby matches 2 run schedule function mcmap_lobby:map/finish_load 5t replace
