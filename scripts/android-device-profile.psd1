@{
    ApiLevel = 35
    ImageVariant = 'google_apis'
    Abi = 'x86_64'
    BuildTools = '36.0.0'
    AvdName = 'svc_test'
    Device = 'pixel_5'
    Hardware = @{
        'hw.lcd.width' = '1080'
        'hw.lcd.height' = '2340'
        'hw.lcd.density' = '440'
        'hw.ramSize' = '2048'
        'hw.cpu.ncore' = '4'
        'disk.dataPartition.size' = '6442450944'
    }
    BootFlags = @('-no-window', '-no-audio', '-no-boot-anim', '-no-snapshot', '-gpu', 'swiftshader', '-accel', 'on')
}
