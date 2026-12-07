execute unless dimension minecraft:overworld run tellraw @s {"nbt":"point_wrong_dimension","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if entity @s[type=minecraft:player] if dimension minecraft:overworld run function mcmap_b:internal/register
