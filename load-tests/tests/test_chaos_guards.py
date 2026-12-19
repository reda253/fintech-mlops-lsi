import importlib.util
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import Mock

SCRIPT=Path(__file__).resolve().parents[1]/'experiment.py'
spec=importlib.util.spec_from_file_location('chaos_guards',SCRIPT)
module=importlib.util.module_from_spec(spec); spec.loader.exec_module(module)


class ChaosGuardTests(unittest.TestCase):
    def test_all_nine_scenarios_default_to_no_execution(self):
        for name in module.TARGETS:
            result=subprocess.run([sys.executable,'-B',str(SCRIPT),'--name',name,'--context','fixture-invalid'],
                                  text=True,capture_output=True,check=True)
            self.assertFalse(json.loads(result.stdout)['execute'])

    def test_no_scenario_accepts_an_unapproved_context_for_execution(self):
        for name in module.TARGETS:
            result=subprocess.run([sys.executable,'-B',str(SCRIPT),'--name',name,'--context','fixture-invalid','--execute'],
                                  text=True,capture_output=True)
            self.assertNotEqual(result.returncode,0)

    def test_node_guard_checks_pvcs_outside_data_namespace(self):
        pod={'metadata':{'namespace':'ml'},'spec':{'nodeName':'worker', 'volumes':[
            {'persistentVolumeClaim':{'claimName':'artifacts'}}]}}
        with self.assertRaises(RuntimeError): module.node_data_guard([pod],'worker')
        module.node_data_guard([pod],'other-worker')

    def test_uncontrolled_or_wrong_data_owner_is_refused(self):
        pod={'metadata':{'ownerReferences':[]}}
        with self.assertRaises(RuntimeError): module.controlled_pod(pod,'postgres','data')
        pod['metadata']['ownerReferences']=[{'controller':True,'kind':'ReplicaSet','name':'postgres-rs','uid':'fixture'}]
        with self.assertRaises(RuntimeError): module.controlled_pod(pod,'postgres','data')

    def test_only_running_ready_nonterminating_pods_are_selected(self):
        pod={'metadata':{},'status':{'phase':'Running','conditions':[{'type':'Ready','status':'True'}]}}
        self.assertEqual(module.ready_pods([pod]),[pod])
        pod['metadata']['deletionTimestamp']='fixture'
        self.assertEqual(module.ready_pods([pod]),[])

    def test_recovery_follows_the_same_controller_and_its_current_desired_count(self):
        pod={'metadata':{'uid':'replacement','ownerReferences':[{'controller':True,'uid':'owner'}]},
             'status':{'phase':'Running','conditions':[{'type':'Ready','status':'True'}]}}
        self.assertTrue(module.recovered_pods([pod],'removed','owner',1))
        self.assertFalse(module.recovered_pods([pod],'removed','other-owner',1))
        self.assertFalse(module.recovered_pods([pod],'removed','owner',0))

    def test_node_fault_duration_cannot_hide_the_detection_and_toleration_window(self):
        result=subprocess.run([sys.executable,'-B',str(SCRIPT),'--name','C5','--seconds','30','--context','fixture'],
                              capture_output=True,text=True)
        self.assertNotEqual(result.returncode,0)

    def test_delete_is_uid_conditional_without_force_or_volume_deletion(self):
        run=Mock()
        module.delete_selected_pod('fixture','data',{'metadata':{'name':'postgres-0','uid':'fixture-uid'}},run)
        args=run.call_args
        self.assertEqual(json.loads(args.kwargs['input'])['preconditions'],{'uid':'fixture-uid'})
        self.assertIn('/api/v1/namespaces/data/pods/postgres-0',args.args[0])
        self.assertNotIn('--force',args.args[0])
        run.side_effect=subprocess.CalledProcessError(1,['fixture'])
        with self.assertRaises(subprocess.CalledProcessError):
            module.delete_selected_pod('fixture','data',{'metadata':{'name':'postgres-0','uid':'other'}},run)

    def test_real_kubectl_uid_preconditions_against_loopback_mock_api_only(self):
        observed=[]
        class Handler(BaseHTTPRequestHandler):
            def do_DELETE(self):
                if self.headers.get('Transfer-Encoding','').lower() == 'chunked':
                    body=b''
                    while True:
                        size=int(self.rfile.readline().split(b';',1)[0],16)
                        if not size:
                            self.rfile.readline(); break
                        body+=self.rfile.read(size); self.rfile.readline()
                else:
                    body=self.rfile.read(int(self.headers['Content-Length']))
                data=json.loads(body)
                observed.append(data)
                code=200 if data.get('preconditions',{}).get('uid')=='selected-uid' else 409
                self.send_response(code); self.send_header('Content-Type','application/json'); self.end_headers()
                self.wfile.write(json.dumps({'apiVersion':'v1','kind':'Status','status':'Success' if code==200 else 'Failure',
                                            'reason':'Conflict' if code==409 else '', 'code':code}).encode())
            def log_message(self,*args): pass
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler)
        thread=threading.Thread(target=server.serve_forever,daemon=True); thread.start()
        try:
            with tempfile.TemporaryDirectory() as tmp:
                config=Path(tmp)/'isolated-kubeconfig.json'
                config.write_text(json.dumps({'apiVersion':'v1','kind':'Config','clusters':[
                    {'name':'loopback','cluster':{'server':f'http://127.0.0.1:{server.server_port}'}}],
                    'contexts':[{'name':'fixture','context':{'cluster':'loopback','user':'fixture'}}],
                    'current-context':'fixture','users':[{'name':'fixture','user':{}}]}))
                def run(command,**kwargs):
                    return subprocess.run(command[:1]+['--kubeconfig',str(config)]+command[1:],**kwargs)
                module.delete_selected_pod('fixture','fixture',{'metadata':{'name':'fixture-pod','uid':'selected-uid'}},run)
                with self.assertRaises(subprocess.CalledProcessError):
                    module.delete_selected_pod('fixture','fixture',{'metadata':{'name':'fixture-pod','uid':'stale-uid'}},run)
            self.assertEqual([x['preconditions']['uid'] for x in observed],['selected-uid','stale-uid'])
        finally:
            server.shutdown();server.server_close();thread.join()
