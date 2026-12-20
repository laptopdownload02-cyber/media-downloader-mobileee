sample-720.mp4 is a generated one-second synthetic test fixture with a solid green frame and 440 Hz sine audio. It exists only under androidTest.
Generated using:
ffmpeg -f lavfi -i color=c=0x325744:s=1280x720:r=24:d=1 -f lavfi -i sine=frequency=440:sample_rate=44100:duration=1 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -shortest sample-720.mp4
