import unittest
from unittest.mock import patch
import numpy as np
from forbantearny.playground import mic_adapter as m
from forbantearny.playground.registry import new_instance, invoke, close_instance, describe


class MicrophoneTest(unittest.TestCase):
    def test_ring_and_discontinuity(self):
        mic=m.Microphone();mic.rate=100
        mic.append(np.ones((800,1),np.float32))
        mic.append(np.zeros((500,1),np.float32))
        x,r=mic.snapshot(10)
        self.assertEqual(len(x),1000)
        self.assertEqual(x.sum(),500)
        mic.append(np.ones((20,1),np.float32),True)
        self.assertEqual(mic.info()["frames"],20)
        self.assertEqual(mic.info()["overflows"],1)

    def test_live_signal_does_not_replace_source(self):
        instances={}
        instance=new_instance(instances,"signal","s")
        mic=m.get(instance);mic.rate=22050
        t=np.arange(8192)/mic.rate
        mic.append((.3*np.sin(2*np.pi*220*t)).astype(np.float32)[:,None])
        result=invoke(instances,"s","mic-analyze",["spectrum",4096,"mono",2000])
        self.assertAlmostEqual(result["view"]["pitch_hz"],220,delta=3)
        self.assertEqual(instance["state"]["clip"][2],"Synthetic tone")
        invoke(instances,"s","mic-use",[.1])
        self.assertEqual(instance["state"]["clip"][2],"Microphone capture")
        close_instance(instances,"s")

    def test_all_sound_groups_and_mixer(self):
        for cap in m.GROUPS:
            self.assertIn("mic-start",describe(cap)[cap]["operations"])
        instances={}
        instance=new_instance(instances,"tone-mixer","t")
        mic=m.get(instance)
        mic.append(np.full((4410,1),.1,np.float32))
        result=invoke(instances,"t","mic-mix",[.1,.25])
        self.assertEqual(result["audio"]["frames"],4410)
        with patch("forbantearny.audio.play") as play:
            invoke(instances,"t","mic-mix-play",[])
            self.assertEqual(play.call_args.args[0].shape,(4410,2))
        close_instance(instances,"t")
