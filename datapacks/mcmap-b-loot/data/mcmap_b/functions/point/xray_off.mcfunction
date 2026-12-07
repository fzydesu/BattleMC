function mcmap_b:internal/clear_xray
tellraw @s {"nbt":"point_xray_off","storage":"mcmap:messages","interpret":true,"color":"gray"}
